package com.quern.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModelProvider
import com.quern.app.data.sync.DeviceLinkClient
import com.quern.app.data.sync.PendingDeviceLink
import com.quern.app.ui.QuernApp
import com.quern.app.ui.QuernViewModel
import com.quern.app.ui.components.isTvHardware

class MainActivity : ComponentActivity() {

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

        setContent {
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
        (application as QuernApplication).container.updateManager.onActivityResumed(this)
    }

    override fun onPause() {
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
