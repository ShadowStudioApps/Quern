package com.quern.app

import android.app.Application
import android.os.Process
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.quern.app.data.local.AppIconManager
import com.quern.app.di.AppContainer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class QuernApplication : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        if (isPluginSandboxProcess()) return
        container = AppContainer(this)
        if (container.syncEngine.hasPendingAccountReset()) {
            runCatching {
                runBlocking { container.syncEngine.finishPendingAccountReset() }
            }.onFailure { err ->
                Log.w("QuernApp", "Pending account reset failed at startup: ${err.javaClass.simpleName}")
            }
        }
        applySavedLauncherIcon()
        container.syncEngine.start()
    }

    internal fun applySavedLauncherIcon() {
        val selected = container.settingsStore.settings.value.appIcon
        if (!AppIconManager.needsApply(this, selected)) return
        appScope.launch {
            runCatching {
                AppIconManager.reconcileSavedIcon(this@QuernApplication) {
                    container.settingsStore.settings.value.appIcon
                }
            }
        }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { container.httpClient }
        .memoryCache {
            MemoryCache.Builder(this)
                // 36 MB cap avoids poster eviction during 85% scrolling while bounding TV Native Heap + GL mtrack.
                .maxSizeBytes(36 * 1024 * 1024)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("quern_image_cache"))
                .maxSizeBytes(150L * 1024L * 1024L)
                .build()
        }
        .allowHardware(true)
        .crossfade(180)
        .respectCacheHeaders(false)
        .build()

    companion object {
        /**
         * API 24+ safe detection for the isolated `:plugin` sandbox process.
         * Avoids API 28+ `Process.isIsolated()` and `Application.getProcessName()`.
         */
        internal fun isPluginSandboxProcess(): Boolean {
            val appId = Process.myUid() % 100_000
            if (appId in 90_000..99_999) return true
            val cmdline = runCatching {
                File("/proc/self/cmdline").readText(Charsets.ISO_8859_1)
                    .substringBefore('\u0000')
                    .trim()
            }.getOrNull().orEmpty()
            return cmdline.contains(":plugin")
        }
    }
}
