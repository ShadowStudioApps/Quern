package com.quern.app.data.stability

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class DiagnosticReportInput(
    val generatedAtMs: Long = System.currentTimeMillis(),
    val appVersionName: String,
    val appVersionCode: Int,
    val deviceManufacturer: String,
    val deviceModel: String,
    val androidVersion: String,
    val androidSdkInt: Int,
    val layoutClass: String,
    val isTvHardware: Boolean,
    val themeName: String,
    val amoledPureBlack: Boolean,
    val interfaceSizePercent: Int,
    val safeModeActive: Boolean,
    val addonsCount: Int,
    val pluginsCount: Int,
    val serversCount: Int,
    val profilesCount: Int,
    val syncSignedIn: Boolean,
    val syncStateLabel: String,
    val lastSyncedAtMs: Long? = null,
    val roomVersion: Int,
    val crashes: List<CrashRecord>,
    val metrics: MetricsSnapshot,
    val knownSecrets: Collection<String> = emptyList()
)

/**
 * Formats a sanitized plain-text diagnostic report for Settings > About > Diagnostic report.
 * Never includes emails, URLs, IPs, tokens, Debrid keys, or file paths.
 */
object DiagnosticReportBuilder {

    fun build(input: DiagnosticReportInput): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        val raw = buildString {
            appendLine("Quern Diagnostic Report")
            appendLine("=======================")
            appendLine("Generated (UTC): ${fmt.format(Date(input.generatedAtMs))}")
            appendLine()
            appendLine("[App & Device]")
            appendLine("App version: ${input.appVersionName} (${input.appVersionCode})")
            appendLine("Device: ${input.deviceManufacturer} ${input.deviceModel}".trim())
            appendLine("Android: ${input.androidVersion} (API ${input.androidSdkInt})")
            appendLine("Hardware: ${if (input.isTvHardware) "TV" else "Phone/Tablet"}")
            appendLine("Layout class: ${input.layoutClass}")
            appendLine("Safe Mode: ${if (input.safeModeActive) "ACTIVE" else "off"}")
            appendLine()
            appendLine("[Appearance]")
            appendLine("Theme: ${input.themeName}")
            appendLine("AMOLED pure black: ${if (input.amoledPureBlack) "on" else "off"}")
            appendLine("Interface size: ${input.interfaceSizePercent}%")
            appendLine()
            appendLine("[Counts & Storage]")
            appendLine("Addons: ${input.addonsCount}")
            appendLine("Plugins: ${input.pluginsCount}")
            appendLine("Media servers: ${input.serversCount}")
            appendLine("Profiles: ${input.profilesCount}")
            appendLine("Room schema version: v${input.roomVersion}")
            appendLine()
            appendLine("[Sync]")
            appendLine("Account signed in: ${if (input.syncSignedIn) "yes" else "no"}")
            appendLine("Sync status: ${input.syncStateLabel}")
            if (input.lastSyncedAtMs != null && input.lastSyncedAtMs > 0L) {
                appendLine("Last synced (UTC): ${fmt.format(Date(input.lastSyncedAtMs))}")
            }
            appendLine()
            appendLine("[Local Metrics]")
            val m = input.metrics
            val rateStr = m.failureRate?.let {
                String.format(Locale.US, "%.1f%% (%d/%d)", it * 100.0, m.playbackFailures, m.playbackStarts)
            } ?: "N/A (0/0)"
            appendLine("Playback starts: ${m.playbackStarts}")
            appendLine("Playback failures: ${m.playbackFailures}")
            appendLine("Playback failure rate: $rateStr")
            appendLine("Source switches: ${m.sourceSwitches}")
            if (m.events.isEmpty()) {
                appendLine("Recent events: none")
            } else {
                appendLine("Recent events (last ${m.events.size}):")
                m.events.forEach { ev ->
                    val dur = ev.durationMs?.let { " ${it}ms" }.orEmpty()
                    val det = ev.detail?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                    appendLine("  - ${ev.formattedTimestampUtc()} ${ev.type.name}$dur$det")
                }
            }
            appendLine()
            appendLine("[Recent Crashes (last ${input.crashes.size})]")
            if (input.crashes.isEmpty()) {
                appendLine("None recorded.")
            } else {
                input.crashes.reversed().forEachIndexed { idx, crash ->
                    appendLine("--- Crash #${idx + 1} ---")
                    appendLine("Time (UTC): ${crash.formattedTimestampUtc()}")
                    appendLine("App version: ${crash.appVersionName} (${crash.appVersionCode})")
                    appendLine("Thread: ${crash.threadName}")
                    appendLine("Exception: ${crash.exceptionClass}")
                    if (crash.message.isNotBlank()) {
                        appendLine("Message: ${crash.message}")
                    }
                    appendLine(crash.stackTrace)
                }
            }
        }

        // Defense-in-depth: sanitize the entire report again so no URL, IP, email, token,
        // Debrid key, or path can ever survive in any field.
        return DiagnosticSanitizer.sanitizeMultiline(raw, input.knownSecrets)
    }
}
