package com.quern.app.di

import android.content.Context
import com.quern.app.data.QuernRepository
import com.quern.app.data.addons.AddonRepository
import com.quern.app.data.addons.StremioAddonClient
import com.quern.app.data.debrid.AllDebridClient
import com.quern.app.data.debrid.DebridManager
import com.quern.app.data.debrid.PremiumizeClient
import com.quern.app.data.debrid.RealDebridClient
import com.quern.app.data.debrid.TorBoxClient
import com.quern.app.data.local.QuernDatabase
import com.quern.app.data.local.SecureVault
import com.quern.app.data.local.SettingsStore
import com.quern.app.data.metadata.TmdbClient
import com.quern.app.data.metadata.TraktClient
import com.quern.app.data.plugins.PluginRepositoryManager
import com.quern.app.data.plugins.PluginStreamRunner
import com.quern.app.data.servers.JellyfinEmbyClient
import com.quern.app.data.servers.MediaServerManager
import com.quern.app.data.servers.PlexClient
import com.quern.app.data.servers.WebDavClient
import com.quern.app.data.stability.CrashStore
import com.quern.app.data.stability.LocalMetricsTracker
import com.quern.app.data.stability.SafeModeController
import com.quern.app.data.sync.CloudSyncManager
import com.quern.app.data.sync.QuernAccount
import com.quern.app.data.sync.QuernSyncEngine
import com.quern.app.data.update.AppUpdateManager
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import com.quern.app.data.servers.MediaServerAuthInterceptor
import java.util.concurrent.TimeUnit

class AppContainer(
    context: Context,
    val crashStore: CrashStore,
    val safeModeController: SafeModeController,
    val metricsTracker: LocalMetricsTracker
) {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** Bounded callTimeout for short auth/sync API calls (leaves [httpClient] uncapped for APK downloads). */
    val apiHttpClient: OkHttpClient = httpClient.newBuilder()
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Debrid calls block while resolving a source, so each one needs its own deadline. */
    private val debridHttpClient: OkHttpClient = httpClient.newBuilder()
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    val vault: SecureVault = SecureVault(context)
    val settingsStore: SettingsStore = SettingsStore(context)
    // Rows saved before profiles were separated move to the profile that is active at upgrade time.
    val database: QuernDatabase = QuernDatabase.build(context, settingsStore.settings.value.activeProfileId)

    val torBoxClient = TorBoxClient(debridHttpClient, json)
    val realDebridClient = RealDebridClient(debridHttpClient, json)
    val allDebridClient = AllDebridClient(debridHttpClient, json)
    val premiumizeClient = PremiumizeClient(debridHttpClient, json)

    val debridManager = DebridManager(
        vault = vault,
        torBoxClient = torBoxClient,
        realDebridClient = realDebridClient,
        allDebridClient = allDebridClient,
        premiumizeClient = premiumizeClient
    )

    private val serverApiClient = httpClient.newBuilder()
        .addNetworkInterceptor(MediaServerAuthInterceptor())
        .build()
    val jellyfinEmbyClient = JellyfinEmbyClient(serverApiClient, json)
    val plexClient = PlexClient(serverApiClient, json)
    val webDavClient = WebDavClient(httpClient)

    val serverManager = MediaServerManager(
        dao = database.mediaServerDao(),
        vault = vault,
        jellyfinEmbyClient = jellyfinEmbyClient,
        plexClient = plexClient,
        webDavClient = webDavClient
    )

    val mediaHttpClient = httpClient.newBuilder()
        .addNetworkInterceptor(MediaServerAuthInterceptor(serverManager::credentials))
        .build()

    val stremioAddonClient = StremioAddonClient(httpClient, json)
    val addonRepository = AddonRepository(
        dao = database.addonDao(),
        client = stremioAddonClient,
        debridManager = debridManager,
        json = json,
        context = context.applicationContext
    )

    val tmdbClient = TmdbClient(httpClient, json, vault)
    val traktClient = TraktClient(httpClient, json, vault)
    val pluginRepositoryManager = PluginRepositoryManager(database, settingsStore)
    val pluginStreamRunner = PluginStreamRunner(context.applicationContext, database.pluginDao())

    init {
        // Silent off-main-thread cleanup of retired rating cache files.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                java.io.File(context.applicationContext.noBackupFilesDir, "kids_rating_cache_v1.json").delete()
                java.io.File(context.applicationContext.noBackupFilesDir, "kids_rating_cache_v1.json.tmp").delete()
            }
        }
    }

    val codecMemoryStore = com.quern.app.data.local.CodecMemoryStore(context.applicationContext)

    val repository = QuernRepository(
        addonRepository = addonRepository,
        debridManager = debridManager,
        serverManager = serverManager,
        tmdbClient = tmdbClient,
        traktClient = traktClient,
        database = database,
        historyDao = database.watchHistoryDao(),
        favoriteDao = database.favoriteDao(),
        tombstoneDao = database.tombstoneDao(),
        sourceMemoryDao = database.sourceMemoryDao(),
        codecMemoryStore = codecMemoryStore,
        activeProfileId = settingsStore.settings.map { it.activeProfileId },
        currentProfileId = { settingsStore.settings.value.activeProfileId }
    )

    /** Quern account on Shadow Studio's server (sign up / sign in / session / encryption key). */
    val quernAccount = QuernAccount(
        httpClient = apiHttpClient,
        json = json,
        vault = vault
    )

    /** Account sync (docs/account-sync-format.md). Started by QuernApplication. */
    val syncEngine = QuernSyncEngine(
        context = context.applicationContext,
        account = quernAccount,
        pluginManager = pluginRepositoryManager,
        releasePluginSandbox = pluginStreamRunner::releaseSandbox,
        database = database,
        settingsStore = settingsStore,
        addonDao = database.addonDao(),
        addonRepository = addonRepository,
        debridManager = debridManager,
        serverManager = serverManager,
        tmdbClient = tmdbClient,
        traktClient = traktClient,
        favoriteDao = database.favoriteDao(),
        historyDao = database.watchHistoryDao(),
        tombstoneDao = database.tombstoneDao(),
        vault = vault,
        json = json
    )

    val cloudSyncManager = CloudSyncManager(
        httpClient = httpClient,
        json = json,
        vault = vault,
        repository = repository,
        settingsStore = settingsStore
    )

    val updateManager = AppUpdateManager(
        context = context.applicationContext,
        httpClient = httpClient,
        json = json
    )
}
