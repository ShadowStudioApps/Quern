package com.quern.app.data.stability

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
data class CrashRecord(
    val timestampMs: Long,
    val appVersionName: String,
    val appVersionCode: Int,
    val threadName: String,
    val exceptionClass: String,
    val message: String,
    val stackTrace: String,
    val inDetails: Boolean = false
) {
    fun formattedTimestampUtc(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(timestampMs))
    }
}

/**
 * Local-only ring buffer of the last [MAX_CRASHES] uncaught exceptions.
 * Writes synchronously without coroutines or Room so it completes safely inside
 * an UncaughtExceptionHandler before handing off to the previous handler.
 */
class CrashStore(
    private val file: File,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun readCrashes(): List<CrashRecord> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) emptyList()
            else json.decodeFromString<List<CrashRecord>>(raw)
        }.getOrDefault(emptyList())
    }

    fun recordCrash(
        thread: Thread,
        throwable: Throwable,
        appVersionName: String,
        appVersionCode: Int,
        inDetails: Boolean,
        knownSecrets: Collection<String> = emptyList()
    ): CrashRecord {
        val sanitizedMsg = DiagnosticSanitizer.sanitizeMessage(
            throwable.message.orEmpty(),
            knownSecrets
        )
        val sanitizedTrace = DiagnosticSanitizer.formatSanitizedStackTrace(
            throwable = throwable,
            knownSecrets = knownSecrets
        )
        val record = CrashRecord(
            timestampMs = clockMs(),
            appVersionName = appVersionName,
            appVersionCode = appVersionCode,
            threadName = DiagnosticSanitizer.sanitizeMessage(thread.name, knownSecrets),
            exceptionClass = throwable.javaClass.name,
            message = sanitizedMsg,
            stackTrace = sanitizedTrace,
            inDetails = inDetails
        )
        appendRecord(record)
        return record
    }

    internal fun appendRecord(record: CrashRecord) = synchronized(lock) {
        runCatching {
            file.parentFile?.mkdirs()
            val updated = (readCrashes() + record).takeLast(MAX_CRASHES)
            val encoded = json.encodeToString(updated)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(encoded, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(encoded, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    fun clear() = synchronized(lock) {
        runCatching {
            if (file.exists()) file.delete()
        }
    }

    companion object {
        const val MAX_CRASHES = 5
        const val FILE_NAME = "crashes.json"
    }
}
