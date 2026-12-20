package com.luminareader

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import com.luminareader.core.datastore.AppAppearanceMode
import com.luminareader.core.designsystem.LuminaTheme
import com.luminareader.feature.reader.ui.LocalVolumeKeyDispatcher
import com.luminareader.feature.reader.ui.VolumeKeyDispatcher
import com.luminareader.navigation.LuminaAppShell
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val volumeKeyDispatcher = VolumeKeyDispatcher()
    private var consumedVolumeKeyDown = false
    private val pendingExternalUris = MutableStateFlow<List<Uri>>(emptyList())
    private val pendingShortcutAction = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureIncomingIntent(intent)

        val appContainer = (application as LuminaApp).container

        setContent {
            val scope = rememberCoroutineScope()
            val systemDark = isSystemInDarkTheme()
            val appearanceMode by appContainer.preferencesRepository.appAppearanceModeFlow
                .collectAsState(initial = AppAppearanceMode.SYSTEM)
            val incomingUris by pendingExternalUris.collectAsState()
            val shortcutAction by pendingShortcutAction.collectAsState()
            val isDark = when (appearanceMode) {
                AppAppearanceMode.SYSTEM -> systemDark
                AppAppearanceMode.LIGHT -> false
                AppAppearanceMode.DARK -> true
            }

            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                )
            }

            CompositionLocalProvider(LocalVolumeKeyDispatcher provides volumeKeyDispatcher) {
                LuminaTheme(darkTheme = isDark) {
                    LuminaAppShell(
                        container = appContainer,
                        appearanceMode = appearanceMode,
                        onSelectAppearanceMode = { mode ->
                            scope.launch {
                                appContainer.preferencesRepository.setAppAppearanceMode(mode)
                            }
                        },
                        incomingExternalUris = incomingUris,
                        onExternalUrisConsumed = { pendingExternalUris.value = emptyList() },
                        shortcutAction = shortcutAction,
                        onShortcutActionConsumed = { pendingShortcutAction.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureIncomingIntent(intent)
    }

    private fun captureIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action == ACTION_CONTINUE_READING || action == ACTION_WIFI_TRANSFER) {
            pendingShortcutAction.value = action
            intent.action = Intent.ACTION_MAIN
            return
        }
        val extracted = extractUrisFromIntent(intent)
        if (extracted.isNotEmpty()) {
            pendingExternalUris.value = extracted
            // 清除已消费的 Intent 数据，避免屏幕旋转或重建时重复导入
            intent.data = null
            intent.action = Intent.ACTION_MAIN
        }
    }

    private fun extractUrisFromIntent(intent: Intent): List<Uri> {
        return when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                listOfNotNull(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list?.filterNotNull().orEmpty()
            }
            else -> emptyList()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val handler = volumeKeyDispatcher.handler
            if (handler != null && handler(keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
                consumedVolumeKeyDown = true
                return true
            }
            consumedVolumeKeyDown = false
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            consumedVolumeKeyDown
        ) {
            consumedVolumeKeyDown = false
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    companion object {
        const val ACTION_CONTINUE_READING = "com.luminareader.action.CONTINUE_READING"
        const val ACTION_WIFI_TRANSFER = "com.luminareader.action.WIFI_TRANSFER"
    }
}
