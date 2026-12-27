package com.inkreader.app.drive

data class PinnedDriveFolder(
    val folderId: String,
    val name: String,
    val url: String
)

data class DriveConnectionConfig(
    val pinnedFolders: List<PinnedDriveFolder> = emptyList(),
    val driveApiKey: String = "",
    val oauthClientId: String = "",
    val oauthClientSecret: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val tokenExpiresAtMs: Long = 0L,
    val connectedEmail: String = "",
    val lastBackupTimeMs: Long = 0L
) {
    val isOAuthConnected: Boolean
        get() = accessToken.isNotBlank() || refreshToken.isNotBlank()
}

data class DriveRemoteItem(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val sizeBytes: Long = -1L,
    val modifiedTime: String = "",
    val webUrl: String = ""
) {
    val extension: String
        get() = name.substringAfterLast('.', "").lowercase()
}

data class DriveFolderListing(
    val folderId: String?,
    val folderTitle: String,
    val items: List<DriveRemoteItem>,
    val nextPageToken: String? = null
)

enum class DriveRefKind {
    FOLDER,
    FILE,
    UNKNOWN
}

data class ParsedDriveRef(
    val id: String,
    val kind: DriveRefKind
)
