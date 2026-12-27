package com.inkreader.app.drive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * Pure Kotlin Google Drive REST v3 + Public Shared Folder/File downloader.
 * Zero Google Play Services SDK dependency so it works out-of-the-box on E-Ink Android devices.
 */
object GoogleDriveClient {

    private const val FILES_API = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD_API = "https://www.googleapis.com/upload/drive/v3/files"
    private const val BACKUP_FOLDER_NAME = "InkReader Backup"
    private const val BACKUP_FILE_NAME = "inkreader_backup.json"

    suspend fun listItems(
        folderId: String?,
        searchQuery: String = "",
        pageToken: String? = null,
        store: DrivePreferencesStore
    ): Result<DriveFolderListing> = withContext(Dispatchers.IO) {
        runCatching {
            val config = store.currentConfig()
            val bearer = resolveBearerToken(config, store)
            val cleanQuery = searchQuery.trim()

            when {
                !bearer.isNullOrBlank() -> listViaDriveV3Api(
                    folderId = folderId,
                    searchQuery = cleanQuery,
                    pageToken = pageToken,
                    bearerToken = bearer,
                    apiKey = null
                )

                !folderId.isNullOrBlank() && config.driveApiKey.isNotBlank() -> listViaDriveV3Api(
                    folderId = folderId,
                    searchQuery = cleanQuery,
                    pageToken = pageToken,
                    bearerToken = null,
                    apiKey = config.driveApiKey
                )

                !folderId.isNullOrBlank() -> listPublicFolderZeroKey(
                    folderId = folderId,
                    searchQuery = cleanQuery
                )

                else -> throw IllegalStateException(
                    "Hãy dán link thư mục Google Drive chia sẻ hoặc kết nối tài khoản Google Drive cá nhân."
                )
            }
        }
    }

    suspend fun resolveSingleFileInfo(
        fileId: String,
        store: DrivePreferencesStore
    ): DriveRemoteItem {
        val fallback = DriveRemoteItem(
            id = fileId,
            name = "drive_$fileId",
            isFolder = false,
            webUrl = "https://drive.google.com/file/d/$fileId/view"
        )
        return withContext(Dispatchers.IO) {
            runCatching {
                val config = store.currentConfig()
                val bearer = resolveBearerToken(config, store)
                val key = config.driveApiKey.trim().takeIf { it.isNotEmpty() }
                if (bearer.isNullOrBlank() && key == null) return@runCatching fallback

                val urlStr = buildString {
                    append("$FILES_API/${urlEnc(fileId)}?fields=id,name,mimeType,size,modifiedTime&supportsAllDrives=true")
                    if (key != null && bearer.isNullOrBlank()) append("&key=").append(urlEnc(key))
                }
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12_000
                    readTimeout = 12_000
                    if (!bearer.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $bearer")
                }
                if (conn.responseCode !in 200..299) return@runCatching fallback
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val mime = json.optString("mimeType")
                DriveRemoteItem(
                    id = json.optString("id", fileId),
                    name = json.optString("name", fallback.name),
                    isFolder = mime == "application/vnd.google-apps.folder",
                    sizeBytes = json.optString("size").toLongOrNull() ?: -1L,
                    modifiedTime = json.optString("modifiedTime"),
                    webUrl = fallback.webUrl
                )
            }.getOrDefault(fallback)
        }
    }

    /**
     * Downloads a Google Drive file cleanly into [destFile].
     * Returns pair of (downloaded File, resolved file display name).
     */
    suspend fun downloadFile(
        fileId: String,
        preferredName: String,
        destFile: File,
        store: DrivePreferencesStore,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<Pair<File, String>> = withContext(Dispatchers.IO) {
        runCatching {
            destFile.parentFile?.mkdirs()
            val config = store.currentConfig()
            val bearer = resolveBearerToken(config, store)
            val key = config.driveApiKey.trim().takeIf { it.isNotEmpty() }

            val downloadedName = when {
                !bearer.isNullOrBlank() -> {
                    val urlStr = "$FILES_API/${urlEnc(fileId)}?alt=media&supportsAllDrives=true"
                    streamDownload(urlStr, destFile, preferredName, bearer, onProgress)
                }
                key != null -> {
                    val urlStr = "$FILES_API/${urlEnc(fileId)}?alt=media&supportsAllDrives=true&key=${urlEnc(key)}"
                    streamDownload(urlStr, destFile, preferredName, null, onProgress)
                }
                else -> {
                    val directUrl = "https://drive.usercontent.google.com/download?id=${urlEnc(fileId)}&export=download&confirm=t"
                    streamDownloadPublicWithConfirm(directUrl, fileId, destFile, preferredName, onProgress)
                }
            }

            if (!destFile.exists() || destFile.length() == 0L) {
                throw IllegalStateException("Tải tệp thất bại hoặc tệp rỗng.")
            }

            // Guard against saving Google Sign-In / error HTML instead of an e-book
            val headBytes = destFile.inputStream().use { input ->
                val buf = ByteArray(256)
                val read = input.read(buf)
                if (read > 0) buf.copyOf(read) else ByteArray(0)
            }
            val headStr = headBytes.toString(Charsets.UTF_8).trimStart()
            if (headStr.startsWith("<!DOCTYPE html", ignoreCase = true) ||
                headStr.startsWith("<html", ignoreCase = true)
            ) {
                destFile.delete()
                throw IllegalStateException(
                    "Google Drive trả về trang HTML thay vì sách. Hãy kiểm tra tệp đã bật quyền 'Bất kỳ ai có đường liên kết' hoặc đăng nhập Google Drive trong ứng dụng."
                )
            }

            destFile to downloadedName
        }
    }

    suspend fun uploadBackupJson(
        jsonContent: String,
        store: DrivePreferencesStore
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val config = store.currentConfig()
            val bearer = resolveBearerToken(config, store)
                ?: throw IllegalStateException("Cần kết nối Google Drive (OAuth) để đồng bộ sao lưu lên Drive cá nhân.")

            val folderId = findOrCreateBackupFolder(bearer)
            val existingBackup = findLatestBackupFile(folderId, bearer)
            val boundary = "inkreader_boundary_${UUID.randomUUID().toString().replace("-", "")}"

            val metadata = JSONObject().apply {
                put("name", BACKUP_FILE_NAME)
                put("mimeType", "application/json")
                if (existingBackup == null) {
                    put("parents", org.json.JSONArray().put(folderId))
                }
            }.toString()

            val bodyStr = buildString {
                append("--$boundary\r\n")
                append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                append(metadata)
                append("\r\n--$boundary\r\n")
                append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                append(jsonContent)
                append("\r\n--$boundary--")
            }

            val urlStr = if (existingBackup != null) {
                "$UPLOAD_API/${urlEnc(existingBackup.id)}?uploadType=multipart"
            } else {
                "$UPLOAD_API?uploadType=multipart"
            }
            val method = if (existingBackup != null) "PATCH" else "POST"
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                doOutput = true
                connectTimeout = 20_000
                readTimeout = 20_000
                setRequestProperty("Authorization", "Bearer $bearer")
                setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            }
            conn.outputStream.use { it.write(bodyStr.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Tải sao lưu lên Drive thất bại (HTTP $code): ${extractGoogleError(raw)}")
            }
            store.updateLastBackupTime(System.currentTimeMillis())
            JSONObject(raw).optString("id")
        }
    }

    suspend fun downloadBackupJsonFromDrive(
        store: DrivePreferencesStore
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val config = store.currentConfig()
            val bearer = resolveBearerToken(config, store)
                ?: throw IllegalStateException("Cần kết nối Google Drive (OAuth) để tải sao lưu từ Drive cá nhân.")
            val folderId = findBackupFolder(bearer)
                ?: throw IllegalStateException("Chưa có thư mục '$BACKUP_FOLDER_NAME' trên Drive của bạn.")
            val backupFile = findLatestBackupFile(folderId, bearer)
                ?: throw IllegalStateException("Chưa tìm thấy tệp $BACKUP_FILE_NAME trên Drive.")

            val conn = (URL("$FILES_API/${urlEnc(backupFile.id)}?alt=media").openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Authorization", "Bearer $bearer")
            }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Không tải được sao lưu (HTTP $code): ${extractGoogleError(raw)}")
            }
            raw
        }
    }

    private suspend fun resolveBearerToken(
        config: DriveConnectionConfig,
        store: DrivePreferencesStore
    ): String? {
        val now = System.currentTimeMillis()
        if (config.accessToken.isNotBlank() &&
            (config.tokenExpiresAtMs == 0L || config.tokenExpiresAtMs - 60_000L > now)
        ) {
            return config.accessToken
        }
        if (config.refreshToken.isNotBlank() && config.oauthClientId.isNotBlank()) {
            val refreshed = GoogleDriveOAuthHelper.refreshAccessToken(
                clientId = config.oauthClientId,
                clientSecret = config.oauthClientSecret,
                refreshToken = config.refreshToken
            ).getOrNull()
            if (refreshed != null) {
                store.saveTokens(
                    accessToken = refreshed.accessToken,
                    refreshToken = refreshed.refreshToken,
                    expiresAtMs = refreshed.expiresAtMs
                )
                return refreshed.accessToken
            }
        }
        return config.accessToken.takeIf { it.isNotBlank() }
    }

    private fun listViaDriveV3Api(
        folderId: String?,
        searchQuery: String,
        pageToken: String?,
        bearerToken: String?,
        apiKey: String?
    ): DriveFolderListing {
        val targetFolder = folderId?.takeIf { it.isNotBlank() }
        val ebookFilter = "(mimeType = 'application/vnd.google-apps.folder' or name contains '.epub' or name contains '.pdf' or name contains '.azw3' or name contains '.mobi' or mimeType = 'application/pdf' or mimeType = 'application/epub+zip')"
        val queryParts = mutableListOf("trashed = false", ebookFilter)

        if (searchQuery.isNotBlank()) {
            val escaped = searchQuery.replace("'", "\\'")
            queryParts += "name contains '$escaped'"
        } else {
            val parentId = targetFolder ?: "root"
            queryParts += "'$parentId' in parents"
        }

        val fullQuery = queryParts.joinToString(" and ")
        val urlStr = buildString {
            append("$FILES_API?q=").append(urlEnc(fullQuery))
            append("&fields=").append(urlEnc("nextPageToken,files(id,name,mimeType,size,modifiedTime,webViewLink)"))
            append("&orderBy=").append(urlEnc("folder,name_natural"))
            append("&pageSize=100&supportsAllDrives=true&includeItemsFromAllDrives=true")
            if (!pageToken.isNullOrBlank()) append("&pageToken=").append(urlEnc(pageToken))
            if (!apiKey.isNullOrBlank()) append("&key=").append(urlEnc(apiKey))
        }

        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        val code = conn.responseCode
        val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException("Google Drive API lỗi (HTTP $code): ${extractGoogleError(raw)}")
        }

        val root = JSONObject(raw)
        val arr = root.optJSONArray("files") ?: org.json.JSONArray()
        val items = buildList {
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                val mime = f.optString("mimeType")
                val name = f.optString("name")
                val isFolder = mime == "application/vnd.google-apps.folder"
                if (isFolder || DriveLinkParser.isSupportedEbookFileName(name) || mime == "application/pdf" || mime == "application/epub+zip") {
                    add(
                        DriveRemoteItem(
                            id = f.getString("id"),
                            name = name,
                            isFolder = isFolder,
                            sizeBytes = f.optString("size").toLongOrNull() ?: -1L,
                            modifiedTime = f.optString("modifiedTime"),
                            webUrl = f.optString("webViewLink")
                        )
                    )
                }
            }
        }
        val title = when {
            searchQuery.isNotBlank() -> "Kết quả: \"$searchQuery\""
            targetFolder == null || targetFolder == "root" -> "Google Drive của tôi"
            else -> "Thư mục Drive"
        }
        return DriveFolderListing(
            folderId = targetFolder,
            folderTitle = title,
            items = items,
            nextPageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() }
        )
    }

    private fun listPublicFolderZeroKey(
        folderId: String,
        searchQuery: String
    ): DriveFolderListing {
        val urlStr = "https://drive.google.com/embeddedfolderview?id=${urlEnc(folderId)}#list"
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11) InkReader/0.1")
        }
        val code = conn.responseCode
        val html = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException("Không mở được thư mục Drive công khai (HTTP $code). Hãy kiểm tra quyền chia sẻ 'Bất kỳ ai có đường liên kết'.")
        }
        if (html.contains("accounts.google.com/ServiceLogin", ignoreCase = true) ||
            html.contains("<title>Google Drive - Access Denied", ignoreCase = true)
        ) {
            throw IllegalStateException("Thư mục này đang đặt riêng tư. Hãy bật 'Bất kỳ ai có đường liên kết đều xem được' hoặc đăng nhập OAuth / gắn API Key.")
        }

        val parsed = DriveLinkParser.parseEmbeddedFolderHtml(html)
        val filtered = if (searchQuery.isBlank()) parsed else {
            parsed.filter { it.name.contains(searchQuery, ignoreCase = true) }
        }
        val title = DriveLinkParser.extractPageTitle(html).ifBlank { "Thư mục Drive chia sẻ" }
        return DriveFolderListing(
            folderId = folderId,
            folderTitle = title,
            items = filtered,
            nextPageToken = null
        )
    }

    private fun streamDownloadPublicWithConfirm(
        initialUrl: String,
        fileId: String,
        destFile: File,
        preferredName: String,
        onProgress: (Long, Long) -> Unit
    ): String {
        val conn = (URL(initialUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11) InkReader/0.1")
        }
        val code = conn.responseCode
        val contentType = conn.contentType.orEmpty()
        if (code in 200..299 && !contentType.contains("text/html", ignoreCase = true)) {
            val resolvedName = DriveLinkParser.parseContentDispositionFileName(conn.getHeaderField("Content-Disposition"))
                ?.takeIf { it.isNotBlank() } ?: preferredName
            copyStreamWithProgress(conn, destFile, onProgress)
            return resolvedName
        }

        // Handle virus-scan confirmation page on large files (>100MB)
        val html = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        val confirmUrl = DriveLinkParser.extractLargeFileConfirmUrl(html)
            ?: "https://drive.google.com/uc?export=download&confirm=t&id=${urlEnc(fileId)}"
        return streamDownload(confirmUrl, destFile, preferredName, null, onProgress)
    }

    private fun streamDownload(
        urlStr: String,
        destFile: File,
        preferredName: String,
        bearerToken: String?,
        onProgress: (Long, Long) -> Unit
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 45_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11) InkReader/0.1")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            val errBody = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            throw IllegalStateException("Lỗi tải từ Drive (HTTP $code): ${extractGoogleError(errBody)}")
        }
        val resolvedName = DriveLinkParser.parseContentDispositionFileName(conn.getHeaderField("Content-Disposition"))
            ?.takeIf { it.isNotBlank() } ?: preferredName
        copyStreamWithProgress(conn, destFile, onProgress)
        return resolvedName
    }

    private fun copyStreamWithProgress(
        conn: HttpURLConnection,
        destFile: File,
        onProgress: (Long, Long) -> Unit
    ) {
        val total = conn.contentLengthLong
        var copied = 0L
        conn.inputStream.use { input ->
            FileOutputStream(destFile).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    copied += n
                    onProgress(copied, total)
                }
            }
        }
    }

    private fun findBackupFolder(bearer: String): String? {
        val q = "name = '$BACKUP_FOLDER_NAME' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        val url = "$FILES_API?q=${urlEnc(q)}&fields=files(id,name)&pageSize=5"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("Authorization", "Bearer $bearer")
        }
        if (conn.responseCode !in 200..299) return null
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val arr = json.optJSONArray("files") ?: return null
        return if (arr.length() > 0) arr.getJSONObject(0).getString("id") else null
    }

    private fun findOrCreateBackupFolder(bearer: String): String {
        findBackupFolder(bearer)?.let { return it }
        val payload = JSONObject().apply {
            put("name", BACKUP_FOLDER_NAME)
            put("mimeType", "application/vnd.google-apps.folder")
        }.toString()
        val conn = (URL(FILES_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $bearer")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException("Không tạo được thư mục sao lưu trên Drive: ${extractGoogleError(raw)}")
        }
        return JSONObject(raw).getString("id")
    }

    private fun findLatestBackupFile(folderId: String, bearer: String): DriveRemoteItem? {
        val q = "'$folderId' in parents and name = '$BACKUP_FILE_NAME' and trashed = false"
        val url = "$FILES_API?q=${urlEnc(q)}&fields=files(id,name,modifiedTime,size)&orderBy=modifiedTime%20desc&pageSize=1"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("Authorization", "Bearer $bearer")
        }
        if (conn.responseCode !in 200..299) return null
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val arr = json.optJSONArray("files") ?: return null
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return DriveRemoteItem(
            id = o.getString("id"),
            name = o.optString("name", BACKUP_FILE_NAME),
            isFolder = false,
            sizeBytes = o.optString("size").toLongOrNull() ?: -1L,
            modifiedTime = o.optString("modifiedTime")
        )
    }

    private fun extractGoogleError(raw: String): String {
        return runCatching {
            val root = JSONObject(raw)
            root.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: raw.take(160)
        }.getOrDefault(raw.take(160))
    }

    private fun urlEnc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
