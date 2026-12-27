package com.inkreader.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.inkreader.app.domain.model.ReadingPreferences
import com.inkreader.app.domain.model.ScreenOrientationLock
import com.inkreader.app.ui.navigation.InkReaderNav
import com.inkreader.app.ui.reader.KeyNavigationBridge
import com.inkreader.app.ui.theme.InkReaderTheme

class MainActivity : ComponentActivity() {
    private var incomingFileUri by mutableStateOf<Uri?>(null)
    private var volumeKeysEnabled: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        disableActivityTransitions(isClose = false)
        enableEdgeToEdge()
        incomingFileUri = extractViewUri(intent)

        val app = application as InkReaderApp

        setContent {
            val preferences by app.preferencesStore.preferencesFlow
                .collectAsStateWithLifecycle(initialValue = ReadingPreferences())

            LaunchedEffect(preferences.volumeKeysTurnPage) {
                volumeKeysEnabled = preferences.volumeKeysTurnPage
            }

            LaunchedEffect(preferences.orientationLock) {
                requestedOrientation = when (preferences.orientationLock) {
                    ScreenOrientationLock.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    ScreenOrientationLock.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    ScreenOrientationLock.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }

            LaunchedEffect(preferences.theme) {
                val isDark = preferences.theme.isDark
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                )
            }

            InkReaderTheme(einkTheme = preferences.theme) {
                InkReaderNav(
                    repository = app.bookRepository,
                    preferencesStore = app.preferencesStore,
                    driveStore = app.drivePreferencesStore,
                    preferences = preferences,
                    incomingFileUri = incomingFileUri,
                    onIncomingFileHandled = { incomingFileUri = null }
                )
            }
        }
    }

    override fun finish() {
        super.finish()
        disableActivityTransitions(isClose = true)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (volumeKeysEnabled) {
            val handler = KeyNavigationBridge.onVolumeKey
            if (handler != null) {
                when (keyCode) {
                    KeyEvent.KEYCODE_VOLUME_DOWN,
                    KeyEvent.KEYCODE_PAGE_DOWN -> if (handler(true)) return true
                    KeyEvent.KEYCODE_VOLUME_UP,
                    KeyEvent.KEYCODE_PAGE_UP -> if (handler(false)) return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractViewUri(intent)?.let { incomingFileUri = it }
    }

    private fun extractViewUri(intent: Intent?): Uri? {
        return if (intent?.action == Intent.ACTION_VIEW) intent.data else null
    }

    private fun disableActivityTransitions(isClose: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                if (isClose) OVERRIDE_TRANSITION_CLOSE else OVERRIDE_TRANSITION_OPEN,
                0,
                0
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
