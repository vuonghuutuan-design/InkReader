package com.inkreader.app.drive

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.inkreader.app.InkReaderApp
import com.inkreader.app.domain.model.BackupOptions
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Reliable WorkManager background worker that syncs reading progress, bookmarks, highlights,
 * shelves, and preferences to Google Drive (`InkReader Backup/inkreader_backup.json`).
 *
 * Uses [GoogleDriveClient.uploadBackupJson], which automatically performs silent OAuth 2.0
 * refresh-token renewal whenever the access token is near expiry — surviving aggressive
 * E-Ink battery savers on iFLYTEK AINOTE Air 2.
 */
class DriveBackupSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? InkReaderApp ?: return Result.failure()
        val config = app.drivePreferencesStore.currentConfig()
        if (!config.isOAuthConnected) {
            return Result.success()
        }

        val exported = app.bookRepository.exportBackupToJson(
            options = BackupOptions(includePreferences = true, includeReplacements = true),
            preferencesStore = app.preferencesStore
        ).getOrElse {
            return if (runAttemptCount < 3) Result.retry() else Result.failure()
        }

        return GoogleDriveClient.uploadBackupJson(
            jsonContent = exported.first,
            store = app.drivePreferencesStore
        ).fold(
            onSuccess = { Result.success(workDataOf(KEY_SYNCED_BOOKS to exported.second)) },
            onFailure = {
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
        )
    }

    companion object {
        const val KEY_SYNCED_BOOKS = "synced_books"
    }
}

/**
 * Reliable WorkManager background worker for downloading and importing large EPUB/PDF/AZW3 books
 * from Google Drive without being killed when the E-Ink screen enters sleep/standby.
 */
class DriveBookDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? InkReaderApp ?: return Result.failure()
        val fileId = inputData.getString(KEY_FILE_ID)?.trim().orEmpty()
        val fileName = inputData.getString(KEY_FILE_NAME)?.trim().orEmpty()
        val webUrl = inputData.getString(KEY_WEB_URL)?.trim().orEmpty()
        if (fileId.isEmpty()) return Result.failure()

        val tempDir = File(applicationContext.cacheDir, "wm_drive_downloads").apply { mkdirs() }
        val tempFile = File(tempDir, "book_${fileId}_${System.currentTimeMillis()}.tmp")

        return try {
            val resolvedName = fileName.ifBlank { "drive_$fileId" }
            val downloadRes = GoogleDriveClient.downloadFile(
                fileId = fileId,
                preferredName = resolvedName,
                destFile = tempFile,
                store = app.drivePreferencesStore,
                onProgress = { downloaded, total ->
                    val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else -1
                    setProgressAsync(workDataOf(KEY_PROGRESS_PCT to pct, KEY_FILE_NAME to resolvedName))
                }
            )
            val (downloadedFile, finalName) = downloadRes.getOrElse {
                return if (runAttemptCount < 3) Result.retry() else Result.failure()
            }

            val importRes = app.bookRepository.importBookFromDownloadedFile(
                downloadedFile = downloadedFile,
                displayName = finalName,
                driveFileId = fileId,
                driveSourceUrl = webUrl.ifBlank { "https://drive.google.com/file/d/$fileId/view" },
                skipIfDuplicate = false
            )
            val importedBook = importRes.getOrElse { return Result.failure() }

            // Pre-index newly downloaded EPUB/AZW3 book into SQLite FTS4 for instant offline search
            app.bookRepository.loadBookContent(importedBook).onSuccess { content ->
                app.bookRepository.ensureBookIndexedForFts(importedBook, content)
            }

            Result.success(workDataOf(KEY_BOOK_ID to importedBook.id, KEY_FILE_NAME to importedBook.title))
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    companion object {
        const val KEY_FILE_ID = "drive_file_id"
        const val KEY_FILE_NAME = "drive_file_name"
        const val KEY_WEB_URL = "drive_web_url"
        const val KEY_PROGRESS_PCT = "progress_pct"
        const val KEY_BOOK_ID = "imported_book_id"
    }
}

/**
 * Coordinates WorkManager constraints & unique work policies for E-Ink background Drive sync.
 */
object DriveSyncScheduler {
    private const val PERIODIC_BACKUP_WORK_NAME = "inkreader_periodic_drive_backup"
    private const val IMMEDIATE_BACKUP_WORK_NAME = "inkreader_immediate_drive_backup"

    private fun connectedNetworkConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(false)
        .build()

    fun schedulePeriodicBackupSync(context: Context) {
        val request = PeriodicWorkRequestBuilder<DriveBackupSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(connectedNetworkConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_BACKUP_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun enqueueImmediateBackupSync(context: Context) {
        val request = OneTimeWorkRequestBuilder<DriveBackupSyncWorker>()
            .setConstraints(connectedNetworkConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            IMMEDIATE_BACKUP_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun enqueueBookDownload(
        context: Context,
        fileId: String,
        fileName: String,
        webUrl: String
    ) {
        val request = OneTimeWorkRequestBuilder<DriveBookDownloadWorker>()
            .setConstraints(connectedNetworkConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .setInputData(
                workDataOf(
                    DriveBookDownloadWorker.KEY_FILE_ID to fileId,
                    DriveBookDownloadWorker.KEY_FILE_NAME to fileName,
                    DriveBookDownloadWorker.KEY_WEB_URL to webUrl
                )
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "inkreader_drive_dl_$fileId",
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
