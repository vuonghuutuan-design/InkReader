package com.inkreader.app.drive

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.drivePrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "inkreader_drive_config"
)

class DrivePreferencesStore(private val context: Context) {

    private object Keys {
        val PINNED_FOLDERS_JSON = stringPreferencesKey("pinned_folders_json")
        val DRIVE_API_KEY = stringPreferencesKey("drive_api_key")
        val OAUTH_CLIENT_ID = stringPreferencesKey("oauth_client_id")
        val OAUTH_CLIENT_SECRET = stringPreferencesKey("oauth_client_secret")
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val TOKEN_EXPIRES_AT_MS = longPreferencesKey("token_expires_at_ms")
        val CONNECTED_EMAIL = stringPreferencesKey("connected_email")
        val LAST_BACKUP_TIME_MS = longPreferencesKey("last_backup_time_ms")
    }

    val configFlow: Flow<DriveConnectionConfig> = context.drivePrefsDataStore.data.map { prefs ->
        fromPrefs(prefs)
    }

    suspend fun currentConfig(): DriveConnectionConfig = configFlow.first()

    suspend fun pinFolder(folder: PinnedDriveFolder) {
        context.drivePrefsDataStore.edit { prefs ->
            val current = decodeFolders(prefs[Keys.PINNED_FOLDERS_JSON].orEmpty())
            val filtered = current.filterNot { it.folderId == folder.folderId }
            prefs[Keys.PINNED_FOLDERS_JSON] = encodeFolders(listOf(folder) + filtered)
        }
    }

    suspend fun unpinFolder(folderId: String) {
        context.drivePrefsDataStore.edit { prefs ->
            val current = decodeFolders(prefs[Keys.PINNED_FOLDERS_JSON].orEmpty())
            prefs[Keys.PINNED_FOLDERS_JSON] = encodeFolders(current.filterNot { it.folderId == folderId })
        }
    }

    suspend fun saveCredentials(
        driveApiKey: String,
        oauthClientId: String,
        oauthClientSecret: String
    ) {
        context.drivePrefsDataStore.edit { prefs ->
            prefs[Keys.DRIVE_API_KEY] = driveApiKey.trim()
            prefs[Keys.OAUTH_CLIENT_ID] = oauthClientId.trim()
            prefs[Keys.OAUTH_CLIENT_SECRET] = oauthClientSecret.trim()
        }
    }

    suspend fun saveTokens(
        accessToken: String,
        refreshToken: String? = null,
        expiresAtMs: Long = 0L,
        email: String? = null
    ) {
        context.drivePrefsDataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = accessToken.trim()
            if (refreshToken != null) prefs[Keys.REFRESH_TOKEN] = refreshToken.trim()
            prefs[Keys.TOKEN_EXPIRES_AT_MS] = expiresAtMs
            if (!email.isNullOrBlank()) prefs[Keys.CONNECTED_EMAIL] = email.trim()
        }
    }

    suspend fun updateLastBackupTime(timestampMs: Long) {
        context.drivePrefsDataStore.edit { prefs ->
            prefs[Keys.LAST_BACKUP_TIME_MS] = timestampMs
        }
    }

    suspend fun signOutOAuth() {
        context.drivePrefsDataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = ""
            prefs[Keys.REFRESH_TOKEN] = ""
            prefs[Keys.TOKEN_EXPIRES_AT_MS] = 0L
            prefs[Keys.CONNECTED_EMAIL] = ""
        }
    }

    private fun fromPrefs(prefs: Preferences): DriveConnectionConfig = DriveConnectionConfig(
        pinnedFolders = decodeFolders(prefs[Keys.PINNED_FOLDERS_JSON].orEmpty()),
        driveApiKey = prefs[Keys.DRIVE_API_KEY].orEmpty(),
        oauthClientId = prefs[Keys.OAUTH_CLIENT_ID].orEmpty(),
        oauthClientSecret = prefs[Keys.OAUTH_CLIENT_SECRET].orEmpty(),
        accessToken = prefs[Keys.ACCESS_TOKEN].orEmpty(),
        refreshToken = prefs[Keys.REFRESH_TOKEN].orEmpty(),
        tokenExpiresAtMs = prefs[Keys.TOKEN_EXPIRES_AT_MS] ?: 0L,
        connectedEmail = prefs[Keys.CONNECTED_EMAIL].orEmpty(),
        lastBackupTimeMs = prefs[Keys.LAST_BACKUP_TIME_MS] ?: 0L
    )

    private fun encodeFolders(list: List<PinnedDriveFolder>): String {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(JSONObject().apply {
                put("folderId", f.folderId)
                put("name", f.name)
                put("url", f.url)
            })
        }
        return arr.toString()
    }

    private fun decodeFolders(raw: String): List<PinnedDriveFolder> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.optString("folderId").trim()
                    if (id.isNotEmpty()) {
                        add(
                            PinnedDriveFolder(
                                folderId = id,
                                name = o.optString("name").ifBlank { "Thư mục Drive" },
                                url = o.optString("url").ifBlank { "https://drive.google.com/drive/folders/$id" }
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}
