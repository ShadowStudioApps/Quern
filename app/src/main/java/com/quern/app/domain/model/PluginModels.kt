package com.quern.app.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * A user-installed plugin repository added by manifest URL (e.g. `https://example.com/plugins.json`).
 * Quern never bundles or suggests any plugin repositories.
 */
@Immutable
@Serializable
data class PluginRepository(
    val id: String,
    val manifestUrl: String,
    val name: String,
    val version: String,
    val enabled: Boolean = true,
    val priority: Int = 0,
    val lastUpdatedAt: Long = 0L,
    val manifestEtag: String? = null
)

/**
 * A single plugin entry belonging to a [PluginRepository].
 * Note: [cachedScript] is local-only and must never be included in account sync payloads.
 */
@Immutable
@Serializable
data class InstalledPlugin(
    val repoId: String,
    val pluginId: String,
    val name: String,
    val version: String,
    val scriptUrl: String,
    val scriptSha256: String? = null,
    val supportedTypes: List<MediaType> = emptyList(),
    val declaredHosts: List<String> = emptyList(),
    val cachedScript: String? = null,
    val enabled: Boolean = true,
    val autoDisabled: Boolean = false,
    val consecutiveFailures: Int = 0,
    val priority: Int = 0
) {
    /** Stable composite identifier for UI keys and source memory attribution. */
    val compositeId: String get() = "$repoId/$pluginId"

    /** True when the plugin is enabled by the user and not tripped by the circuit breaker. */
    val isRunnable: Boolean get() = enabled && !autoDisabled
}

/**
 * Validated v1 plugin repository manifest parsed from a remote JSON document.
 */
@Immutable
data class PluginManifest(
    val formatVersion: Int,
    val id: String,
    val name: String,
    val version: String,
    val description: String?,
    val plugins: List<PluginManifestEntry>
) {
    /** Deduplicated, sorted union of all hosts declared across all plugins in this manifest. */
    val allDeclaredHosts: List<String>
        get() = plugins.flatMap { it.hosts }.distinct().sorted()
}

/**
 * A single validated plugin entry inside a v1 [PluginManifest].
 */
@Immutable
data class PluginManifestEntry(
    val id: String,
    val name: String,
    val version: String,
    val scriptUrl: String,
    val sha256: String?,
    val types: List<MediaType>,
    val hosts: List<String>
)

/**
 * Machine-readable rejection reason from the v1 manifest and script validator.
 */
enum class PluginValidationErrorCode {
    MANIFEST_TOO_LARGE,
    SCRIPT_TOO_LARGE,
    INVALID_JSON,
    UNSUPPORTED_FORMAT_VERSION,
    INVALID_REPOSITORY_URL,
    INVALID_REPOSITORY_ID,
    INVALID_REPOSITORY_NAME,
    INVALID_REPOSITORY_VERSION,
    EMPTY_PLUGINS,
    TOO_MANY_PLUGINS,
    DUPLICATE_PLUGIN_ID,
    INVALID_PLUGIN_ID,
    INVALID_PLUGIN_NAME,
    INVALID_PLUGIN_VERSION,
    INVALID_SCRIPT_URL,
    INVALID_SHA256,
    SHA256_MISMATCH,
    INVALID_TYPES,
    INVALID_HOSTS,
    TOO_MANY_HOSTS
}

/**
 * Result of validating a v1 plugin repository manifest or script payload.
 */
sealed interface PluginValidationResult<out T> {
    data class Valid<T>(val value: T) : PluginValidationResult<T>
    data class Invalid(
        val code: PluginValidationErrorCode,
        val message: String
    ) : PluginValidationResult<Nothing>
}
