package com.inkreader.app.ui.navigation

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.inkreader.app.data.preferences.ReadingPreferencesStore
import com.inkreader.app.data.repository.BookRepository
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.drive.DriveConnectionConfig
import com.inkreader.app.drive.DrivePreferencesStore
import com.inkreader.app.drive.DriveViewModel
import com.inkreader.app.ui.drive.DriveScreen
import com.inkreader.app.ui.library.LibraryScreen
import com.inkreader.app.ui.library.LibraryViewModel
import com.inkreader.app.ui.reader.EInkReaderScreen
import com.inkreader.app.ui.reader.ReaderViewModel
import kotlinx.coroutines.flow.first

private object Routes {
    const val LIBRARY = "library"
    const val DRIVE = "drive"
    const val READER = "reader/{bookId}"
    fun reader(bookId: String) = "reader/${Uri.encode(bookId)}"
}

@Composable
fun InkReaderNav(
    repository: BookRepository,
    preferencesStore: ReadingPreferencesStore,
    driveStore: DrivePreferencesStore,
    preferences: ReadingPreferences,
    incomingFileUri: Uri?,
    onIncomingFileHandled: () -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val libraryViewModel: LibraryViewModel = viewModel(
        factory = LibraryViewModel.factory(context, repository, preferencesStore, driveStore)
    )
    val driveConfig by driveStore.configFlow.collectAsStateWithLifecycle(initialValue = DriveConnectionConfig())
    var didAutoOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!didAutoOpen && incomingFileUri == null) {
            didAutoOpen = true
            val initialPrefs = preferencesStore.preferencesFlow.first()
            if (initialPrefs.autoOpenLastBook) {
                val lastBook = repository.observeLibrary().first().firstOrNull {
                    it.lastReadAt != null && it.isDownloadedLocal
                }
                if (lastBook != null) {
                    navController.navigate(Routes.reader(lastBook.id))
                }
            }
        }
    }

    LaunchedEffect(incomingFileUri) {
        if (incomingFileUri != null) {
            didAutoOpen = true
            val importedBook = libraryViewModel.importAndGetBook(incomingFileUri)
            onIncomingFileHandled()
            if (importedBook != null) {
                navController.navigate(Routes.reader(importedBook.id))
            }
        }
    }

    // Zero transitions on NavHost for clean, ghosting-free E-Ink screen switches
    NavHost(
        navController = navController,
        startDestination = Routes.LIBRARY,
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None }
    ) {
        composable(Routes.LIBRARY) {
            LibraryScreen(
                viewModel = libraryViewModel,
                preferences = preferences,
                hasOAuthDrive = driveConfig.isOAuthConnected,
                onThemeChange = { theme -> libraryViewModel.updateTheme(theme) },
                onOpenDrive = { navController.navigate(Routes.DRIVE) },
                onOpenBook = { bookId -> navController.navigate(Routes.reader(bookId)) }
            )
        }

        composable(Routes.DRIVE) {
            val driveViewModel: DriveViewModel = viewModel(
                factory = DriveViewModel.factory(context, repository, driveStore, preferencesStore)
            )
            DriveScreen(
                viewModel = driveViewModel,
                onBack = { navController.popBackStack() },
                onOpenBook = { bookId ->
                    navController.navigate(Routes.reader(bookId)) {
                        popUpTo(Routes.LIBRARY)
                    }
                }
            )
        }

        composable(
            route = Routes.READER,
            arguments = listOf(navArgument("bookId") { type = NavType.StringType })
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getString("bookId").orEmpty()
            val readerViewModel: ReaderViewModel = viewModel(
                key = "reader_$bookId",
                factory = ReaderViewModel.factory(bookId, repository, preferencesStore)
            )
            EInkReaderScreen(
                viewModel = readerViewModel,
                preferences = preferences,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
