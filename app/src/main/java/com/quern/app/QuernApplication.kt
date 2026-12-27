package com.quern.app

import coil.imageLoader
import com.quern.app.data.servers.cleanStoredServerUrls
import android.app.Application
import android.os.Process
import android.os.SystemClock
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.quern.app.data.local.AppIconManager
import com.quern.app.data.stability.CrashStore
import com.quern.app.data.stability.LocalMetricsTracker
import com.quern.app.data.stability.SafeModeController
import com.quern.app.data.stability.SharedPrefsStabilityStore
import com.quern.app.di.AppContainer
import com.quern.app.domain.model.DebridServiceType
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class QuernApplication : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set
    lateinit var crashStore: CrashStore
        private set
    lateinit var safeModeController: SafeModeController
        private set
    lateinit var metricsTracker: LocalMetricsTracker
        private set
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    override fun onCreate() {
        super.onCreate()
        if (isPluginSandboxProcess()) return

        if (BuildConfig.DEBUG) {
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder()
                    .detectDiskWrites()
                    .penaltyLog()
                    .build()
            )
        }

        val stabilityDir = File(filesDir, "stability")
        crashStore = CrashStore(File(stabilityDir, CrashStore.FILE_NAME))
        safeModeController = SafeModeController(
            store = SharedPrefsStabilityStore.open(this),
            elapsedClockMs = { SystemClock.elapsedRealtime() }
        )
        metricsTracker = LocalMetricsTracker(
            file = File(stabilityDir, LocalMetricsTracker.FILE_NAME),
            elapsedClockMs = { SystemClock.elapsedRealtime() }
        ).apply {
            markAppLaunch(safeModeController.launchElapsedMs)
        }
        installCrashHandler()

        container = AppContainer(
            context = this,
            crashStore = crashStore,
            safeModeController = safeModeController,
            metricsTracker = metricsTracker
        )
        if (container.syncEngine.hasPendingAccountReset()) {
            runCatching {
                runBlocking { container.syncEngine.finishPendingAccountReset() }
            }.onFailure { err ->
                Log.w("QuernApp", "Pending account reset failed at startup: ${err.javaClass.simpleName}")
            }
        }
        appScope.launch {
            val prefs = getSharedPreferences("local_migrations", MODE_PRIVATE)
            val key = "server_urls_clean_v2"
            if (!prefs.getBoolean(key, false)) {
                try {
                    container.database.cleanStoredServerUrls()
                    checkNotNull(imageLoader.diskCache).clear()
                    check(prefs.edit().putBoolean(key, true).commit())
                } catch (e: Exception) {
                    Log.w("QuernApp", "URL cleanup will retry: ${e.javaClass.simpleName}")
                }
            }
        }
        // The launcher icon is applied only when the user leaves (MainActivity.onStop): disabling
        // the alias that launched the current task closes the app.
        appScope.launch {
            cacheDir.resolve("backups").listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith("quern-backup-") && file.extension == "json") file.delete()
            }
        }
        container.syncEngine.start()
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                if (::container.isInitialized) {
                    container.settingsStore.flushBlocking()
                }
                safeModeController.onUncaughtCrash()
                val knownSecrets = collectKnownSecretsSafe()
                crashStore.recordCrash(
                    thread = thread,
                    throwable = throwable,
                    appVersionName = BuildConfig.VERSION_NAME,
                    appVersionCode = BuildConfig.VERSION_CODE,
                    inDetails = safeModeController.isInDetails(),
                    knownSecrets = knownSecrets
                )
            } catch (_: Throwable) {
                // Never block chaining to the previous handler.
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun collectKnownSecretsSafe(): List<String> {
        if (!::container.isInitialized) return emptyList()
        return runCatching {
            buildList {
                DebridServiceType.entries.forEach { type ->
                    container.debridManager.getApiKey(type)?.takeIf { it.length >= 4 }?.let(::add)
                }
                container.tmdbClient.getConfig().apiKey.takeIf { it.length >= 4 }?.let(::add)
                BuildConfig.TMDB_DEFAULT_API_KEY.takeIf { it.length >= 4 }?.let(::add)
                container.quernAccount.state.value.email?.takeIf { it.length >= 4 }?.let(::add)
            }
        }.getOrDefault(emptyList())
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
        .okHttpClient { container.mediaHttpClient }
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
