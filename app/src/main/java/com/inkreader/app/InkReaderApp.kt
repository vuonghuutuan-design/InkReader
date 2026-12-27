package com.inkreader.app

import android.app.Application
import com.inkreader.app.data.local.AppDatabase
import com.inkreader.app.data.preferences.ReadingPreferencesStore
import com.inkreader.app.data.repository.BookRepository
import com.inkreader.app.drive.DrivePreferencesStore

class InkReaderApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val preferencesStore: ReadingPreferencesStore by lazy { ReadingPreferencesStore(this) }
    val drivePreferencesStore: DrivePreferencesStore by lazy { DrivePreferencesStore(this) }
    val bookRepository: BookRepository by lazy {
        BookRepository(
            context = this,
            bookDao = database.bookDao()
        )
    }
}
