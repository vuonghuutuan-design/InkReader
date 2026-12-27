package com.inkreader.app.drive

import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Lightweight zero-Play-Services OAuth 2.0 PKCE helper using loopback redirect (`127.0.0.1:<port>`).
 * Works cleanly on E-Ink Android tablets (like iFLYTEK AINOTE Air 2) even without Play Services certification.
 */
object GoogleDriveOAuthHelper {

    private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    private const val USERINFO_ENDPOINT = "https://www.googleapis.com/oauth2/v2/userinfo"
    private const val SCOPES = "https://www.googleapis.com/auth/drive.readonly https://www.googleapis.com/auth/drive.file https://www.googleapis.com/auth/userinfo.email"

    data class AuthResult(
        val accessToken: String,
        val refreshToken: String,
        val expiresAtMs: Long,
        val email: String
    )

    suspend fun runPkceLoopbackSignIn(
        clientId: String,
        clientSecret: String,
        launchBrowser: (String) -> Unit
    ): Result<AuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanClientId = clientId.trim()
            if (cleanClientId.isEmpty()) {
                throw IllegalArgumentException("Chưa nhập Google OAuth Client ID")
            }

            val codeVerifier = generateCodeVerifier()
            val codeChallenge = sha256Base64Url(codeVerifier)
            val expectedState = generateCodeVerifier().take(24)

            val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
            server.soTimeout = 180_000
            val port = server.localPort
            val redirectUri = "http://127.0.0.1:$port/callback"

            try {
                val authUrl = buildString {
                    append(AUTH_ENDPOINT)
                    append("?client_id=").append(urlEnc(cleanClientId))
                    append("&redirect_uri=").append(urlEnc(redirectUri))
                    append("&response_type=code")
                    append("&scope=").append(urlEnc(SCOPES))
                    append("&code_challenge=").append(urlEnc(codeChallenge))
                    append("&code_challenge_method=S256")
                    append("&state=").append(urlEnc(expectedState))
                    append("&access_type=offline")
                    append("&prompt=consent")
                }

                withContext(Dispatchers.Main) {
                    launchBrowser(authUrl)
                }

                var code: String? = null
                var authError: String? = null
                val socket = server.accept()
                socket.use { client ->
                    val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
                    val requestLine = reader.readLine().orEmpty()
                    val pathPart = requestLine.split(" ").getOrNull(1).orEmpty()
                    val parsedUri = Uri.parse("http://127.0.0.1:$port$pathPart")
                    val receivedState = parsedUri.getQueryParameter("state")
                    val err = parsedUri.getQueryParameter("error")
                    val authCode = parsedUri.getQueryParameter("code")

                    val statusHtml: String
                    if (!err.isNullOrBlank()) {
                        authError = "Google từ chối đăng nhập: $err"
                        statusHtml = "<html><body style='font-family:sans-serif;padding:24px;color:#000;background:#fff'><h2>Đăng nhập bị hủy</h2><p>$err</p></body></html>"
                    } else if (receivedState != expectedState || authCode.isNullOrBlank()) {
                        authError = "Mã xác thực OAuth không hợp lệ."
                        statusHtml = "<html><body style='font-family:sans-serif;padding:24px;color:#000;background:#fff'><h2>Lỗi xác thực</h2><p>Hãy thử lại trong InkReader.</p></body></html>"
                    } else {
                        code = authCode
                        statusHtml = "<html><body style='font-family:sans-serif;padding:24px;color:#000;background:#fff'><h2>Kết nối Google Drive thành công</h2><p>Bạn có thể đóng trang này và quay lại InkReader.</p></body></html>"
                    }

                    val bodyBytes = statusHtml.toByteArray(Charsets.UTF_8)
                    val httpResp = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/html; charset=utf-8\r\n")
                        append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    client.getOutputStream().apply {
                        write(httpResp.toByteArray(Charsets.UTF_8))
                        write(bodyBytes)
                        flush()
                    }
                }

                if (authError != null) throw IllegalStateException(authError)
                val finalCode = code ?: throw IllegalStateException("Không nhận được mã xác thực từ Google")

                exchangeCodeForToken(
                    clientId = cleanClientId,
                    clientSecret = clientSecret.trim(),
                    code = finalCode,
                    codeVerifier = codeVerifier,
                    redirectUri = redirectUri
                )
            } finally {
                runCatching { server.close() }
            }
        }
    }

    suspend fun refreshAccessToken(
        clientId: String,
        clientSecret: String,
        refreshToken: String
    ): Result<AuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val form = buildString {
                append("client_id=").append(urlEnc(clientId.trim()))
                if (clientSecret.isNotBlank()) {
                    append("&client_secret=").append(urlEnc(clientSecret.trim()))
                }
                append("&refresh_token=").append(urlEnc(refreshToken.trim()))
                append("&grant_type=refresh_token")
            }
            val json = postForm(TOKEN_ENDPOINT, form)
            val accessToken = json.getString("access_token")
            val expiresIn = json.optLong("expires_in", 3500L)
            AuthResult(
                accessToken = accessToken,
                refreshToken = json.optString("refresh_token").ifBlank { refreshToken },
                expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
                email = ""
            )
        }
    }

    private fun exchangeCodeForToken(
        clientId: String,
        clientSecret: String,
        code: String,
        codeVerifier: String,
        redirectUri: String
    ): AuthResult {
        val form = buildString {
            append("client_id=").append(urlEnc(clientId))
            if (clientSecret.isNotBlank()) {
                append("&client_secret=").append(urlEnc(clientSecret))
            }
            append("&code=").append(urlEnc(code))
            append("&code_verifier=").append(urlEnc(codeVerifier))
            append("&redirect_uri=").append(urlEnc(redirectUri))
            append("&grant_type=authorization_code")
        }
        val json = postForm(TOKEN_ENDPOINT, form)
        val accessToken = json.getString("access_token")
        val refreshToken = json.optString("refresh_token")
        val expiresIn = json.optLong("expires_in", 3500L)
        val email = fetchUserEmail(accessToken)
        return AuthResult(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
            email = email
        )
    }

    private fun fetchUserEmail(accessToken: String): String {
        return runCatching {
            val conn = (URL(USERINFO_ENDPOINT).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else return ""
            val body = stream.bufferedReader().use { it.readText() }
            JSONObject(body).optString("email")
        }.getOrDefault("")
    }

    private fun postForm(urlStr: String, body: String): JSONObject {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val status = conn.responseCode
        val raw = (if (status in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()
            ?.use { it.readText() }
            .orEmpty()
        if (status !in 200..299) {
            val msg = runCatching { JSONObject(raw).optString("error_description").ifBlank { JSONObject(raw).optString("error") } }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: "HTTP $status"
            throw IllegalStateException("OAuth lỗi: $msg")
        }
        return JSONObject(raw)
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun sha256Base64Url(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun urlEnc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
