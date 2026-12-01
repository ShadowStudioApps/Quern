package com.quern.app.ui.screens

import android.content.res.Resources
import androidx.annotation.RawRes
import com.quern.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class OpenSourceLicenseRow(
    val key: String,
    val title: String?,
    val body: String,
    val isVerbatimBlock: Boolean = false
)

internal val OPEN_SOURCE_COMPONENT_ATTRIBUTIONS: List<OpenSourceLicenseRow> = listOf(
    OpenSourceLicenseRow(
        key = "quern_artwork",
        title = "Quern Crystal Profile Avatars, Glass Medallion, Monogram & Backgrounds",
        body = "Original artwork owned by Shadow Studio (45 bundled offline crystal avatars, serif Monogram, and profile backgrounds)"
    ),
    OpenSourceLicenseRow(
        key = "androidx_compose",
        title = "AndroidX & Jetpack Compose / Material3",
        body = "Apache License 2.0 (complete verbatim license text bundled below)"
    ),
    OpenSourceLicenseRow(
        key = "androidx_camerax",
        title = "AndroidX CameraX (camera-core, camera-camera2, camera-lifecycle, camera-view)",
        body = "Apache License 2.0 (complete verbatim license text bundled below)"
    ),
    OpenSourceLicenseRow(
        key = "androidx_media3",
        title = "AndroidX Media3 (ExoPlayer)",
        body = "Apache License 2.0 (complete verbatim license text bundled below)"
    ),
    OpenSourceLicenseRow(
        key = "jellyfin_ffmpeg",
        title = "Jellyfin Media3 FFmpeg Decoder (org.jellyfin.media3:media3-ffmpeg-decoder)",
        body = "Uses code of FFmpeg (https://ffmpeg.org) licensed under the GNU Lesser General Public License version 2.1 or later (LGPL-2.1+). Source code and build scripts are available at https://github.com/jellyfin/jellyfin-androidx-media (complete verbatim LGPL-2.1 text bundled below)."
    ),
    OpenSourceLicenseRow(
        key = "androidx_room",
        title = "AndroidX Room",
        body = "Apache License 2.0 (complete verbatim license text bundled below)"
    ),
    OpenSourceLicenseRow(
        key = "kotlin_libs",
        title = "Kotlin Coroutines & Serialization",
        body = "Apache License 2.0 (complete verbatim license text bundled below)"
    ),
    OpenSourceLicenseRow(
        key = "okhttp",
        title = "OkHttp & Okio (Square)",
        body = "Apache License 2.0 (complete verbatim license text bundled below)"
    ),
    OpenSourceLicenseRow(
        key = "coil",
        title = "Coil Image Loader",
        body = "Apache License 2.0 (complete verbatim license text bundled below)"
    ),
    OpenSourceLicenseRow(
        key = "zxing",
        title = "ZXing Core (QR Generation & Scanning)",
        body = "Apache License 2.0 (complete verbatim license text bundled below)"
    )
)

@Volatile
private var cachedFullLicenseRows: List<OpenSourceLicenseRow>? = null

private const val VERBATIM_CHUNK_LINES = 24

private fun readRawLicenseText(resources: Resources, @RawRes resId: Int): String =
    resources.openRawResource(resId).bufferedReader(Charsets.UTF_8).use { it.readText() }

private fun buildVerbatimChunks(
    keyPrefix: String,
    headerTitle: String,
    rawText: String
): List<OpenSourceLicenseRow> {
    val chunks = rawText.split("\n").chunked(VERBATIM_CHUNK_LINES)
    return chunks.mapIndexed { idx, lines ->
        OpenSourceLicenseRow(
            key = "${keyPrefix}_$idx",
            title = if (idx == 0) headerTitle else null,
            body = lines.joinToString("\n"),
            isVerbatimBlock = true
        )
    }
}

/**
 * Loads all component attributions plus the complete bundled verbatim Apache-2.0 and LGPL-2.1
 * plain-text notices offline from `res/raw/`, chunked into smooth LazyColumn blocks without
 * altering a single character of either license text.
 */
internal suspend fun loadOpenSourceLicenseRows(resources: Resources): List<OpenSourceLicenseRow> {
    cachedFullLicenseRows?.let { return it }
    return withContext(Dispatchers.IO) {
        cachedFullLicenseRows?.let { return@withContext it }
        val apacheText = readRawLicenseText(resources, R.raw.license_apache_2_0)
        val lgplText = readRawLicenseText(resources, R.raw.license_lgpl_2_1)
        val combined = buildList {
            addAll(OPEN_SOURCE_COMPONENT_ATTRIBUTIONS)
            addAll(
                buildVerbatimChunks(
                    keyPrefix = "apache_2_0",
                    headerTitle = "Apache License, Version 2.0 (Complete Verbatim Text)",
                    rawText = apacheText
                )
            )
            addAll(
                buildVerbatimChunks(
                    keyPrefix = "lgpl_2_1",
                    headerTitle = "GNU Lesser General Public License, Version 2.1 (Complete Verbatim Text)",
                    rawText = lgplText
                )
            )
        }
        cachedFullLicenseRows = combined
        combined
    }
}
