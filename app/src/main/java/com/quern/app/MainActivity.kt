package com.quern.app

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import com.quern.app.ui.components.LocalUiSounds
import com.quern.app.ui.components.UiSounds
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModelProvider
import com.quern.app.data.sync.DeviceLinkClient
import com.quern.app.data.sync.PendingDeviceLink
import com.quern.app.ui.IntroGate
import com.quern.app.ui.IntroHandoff
import com.quern.app.ui.IntroHost
import com.quern.app.ui.IntroPlayer
import com.quern.app.ui.LocalIntroHandoff
import com.quern.app.ui.shouldPlayIntro
import com.quern.app.ui.QuernApp
import com.quern.app.ui.QuernViewModel
import com.quern.app.ui.components.isTvHardware

class MainActivity : ComponentActivity() {

    internal val uiSounds = UiSounds()
    internal var introGate = IntroGate(show = false)
        private set
    private val introPlayer = IntroPlayer()
    private val pendingAddonUrl = mutableStateOf<String?>(null)
    private val pendingDeviceLink = mutableStateOf<PendingDeviceLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        val container = (application as QuernApplication).container
        container.updateManager.onAppLaunch(
            container.settingsStore.settings.value.showWhatsNewAfterUpdate
        )
        val viewModel = ViewModelProvider(
            this,
            QuernViewModel.Factory(
                container.repository,
                container.settingsStore,
                container.cloudSyncManager,
                container.quernAccount,
                container.syncEngine,
                container.updateManager,
                container.pluginRepositoryManager,
                container.pluginStreamRunner,
                container.crashStore,
                container.safeModeController,
                container.metricsTracker,
                applicationContext
            )
        )[QuernViewModel::class.java]

        introGate = IntroGate(
            show = shouldPlayIntro(
                freshStart = savedInstanceState == null,
                hasLink = intent?.data != null,
                safeMode = container.safeModeController.isSafeMode,
                recovering = container.safeModeController.hasPendingRecovery
            ),
            onSkip = introPlayer::release
        )
        // Only the "Who's watching?" picker can finish the video's movie.
        val introFlies = introGate.visible && container.settingsStore.settings.value.profiles.size > 1
        val introHandoff = IntroHandoff()
        if (introFlies) introHandoff.begin()

        setContent {
            CompositionLocalProvider(
                LocalUiSounds provides uiSounds,
                LocalIntroHandoff provides introHandoff
            ) {
                IntroHost(introGate, introHandoff, introPlayer, introFlies) {
                    QuernApp(
                        viewModel = viewModel,
                        okHttpClient = container.httpClient,
                        mediaHttpClient = container.mediaHttpClient,
                        pendingDeepLinkAddonUrl = pendingAddonUrl.value,
                        onDeepLinkConsumed = { pendingAddonUrl.value = null },
                        pendingDeviceLink = pendingDeviceLink.value,
                        onDeviceLinkDismissed = { pendingDeviceLink.value = null }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val container = (application as QuernApplication).container
        // Pull account changes made on other devices or the website while the app was in the background.
        container.syncEngine.onForeground()
        // Check GitHub Releases at most once every 12 hours (silent on rate limits / offline).
        container.updateManager.checkIfDue(container.settingsStore.settings.value.updateChannel)
    }

    override fun onResume() {
        super.onResume()
        uiSounds.resume(this)
        (application as QuernApplication).container.updateManager.onActivityResumed(this)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (introGate.key(event.keyCode, event.action)) return true
        uiSounds.key(event)
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        introPlayer.release()
        uiSounds.release()
        super.onDestroy()
    }

    override fun onPause() {
        introGate.skip()
        // The picture may be over while the sound is still ringing out.
        introPlayer.release()
        uiSounds.pause()
        (application as QuernApplication).container.updateManager.onActivityPaused(this)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            (application as QuernApplication).applySavedLauncherIcon()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (BuildConfig.DEBUG && intent?.action == DEBUG_ACTION_SET_LOCAL_UPDATE) {
            val version = intent.getStringExtra("version")?.trim().orEmpty()
            val url = intent.getStringExtra("url")?.trim().orEmpty()
            val size = intent.getLongExtra("size", 0L)
            if (version.isNotBlank() && url.isNotBlank()) {
                (application as QuernApplication).container.updateManager
                    .debugInjectAvailableUpdate(version, url, size)
            }
            return
        }
        val data = intent?.dataString ?: return
        when {
            data.startsWith("stremio://", ignoreCase = true) -> {
                pendingAddonUrl.value = data
            }
            data.startsWith("quern://", ignoreCase = true) -> {
                if (!isTvHardware(this)) {
                    DeviceLinkClient.parseDeepLink(data)?.let { pendingDeviceLink.value = it }
                }
            }
        }
    }

    companion object {
        private const val DEBUG_ACTION_SET_LOCAL_UPDATE = "com.quern.app.DEBUG_SET_LOCAL_UPDATE"
    }
}
