package com.quern.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Coroutine-safe equivalent of [runCatching] that always rethrows [CancellationException]
 * so cancelled jobs never swallow cancellation and overwrite newer UI or sync state.
 */
inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

internal fun JsonElement?.asJsonObjectOrNull(): JsonObject? = this as? JsonObject
internal fun JsonElement?.asJsonArrayOrNull(): JsonArray? = this as? JsonArray
internal fun JsonElement?.asJsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive

internal fun JsonObject.strOrNull(key: String): String? = this[key].asJsonPrimitiveOrNull()?.contentOrNull
internal fun JsonObject.strOrEmpty(key: String): String = strOrNull(key).orEmpty()
internal fun JsonObject.boolOrNull(key: String): Boolean? = this[key].asJsonPrimitiveOrNull()?.booleanOrNull
internal fun JsonObject.intOrNull(key: String): Int? = this[key].asJsonPrimitiveOrNull()?.intOrNull
internal fun JsonObject.longOrNull(key: String): Long? = this[key].asJsonPrimitiveOrNull()?.longOrNull
internal fun JsonObject.floatOrNull(key: String): Float? = this[key].asJsonPrimitiveOrNull()?.floatOrNull
internal fun JsonObject.doubleOrNull(key: String): Double? = this[key].asJsonPrimitiveOrNull()?.doubleOrNull
internal fun JsonObject.objOrNull(key: String): JsonObject? = this[key].asJsonObjectOrNull()
internal fun JsonObject.arrOrNull(key: String): JsonArray? = this[key].asJsonArrayOrNull()
