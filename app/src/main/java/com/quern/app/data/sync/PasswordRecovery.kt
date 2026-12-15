package com.quern.app.data.sync

import kotlinx.serialization.json.*
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal class RemoteRow(
    val section: String,
    val revision: Long,
    val encrypted: Boolean,
    val payload: String?,
    val updatedAtMs: Long
)

class FreshStartOffer internal constructor(
    internal val generation: Long,
    internal val revisions: Map<String, Long>
)

internal object PasswordRecovery {
    fun needsVerification(key: ByteArray, previous: String, restoring: Boolean, mismatch: Boolean) =
        restoring || mismatch || fingerprint(key) != previous

    suspend fun <T> publish(
        sections: List<T>, blocked: Boolean, encrypted: (T) -> Boolean,
        push: suspend (T) -> Unit, device: suspend () -> Unit
    ) {
        for (section in sections) if (!blocked || !encrypted(section)) push(section)
        device()
    }

    fun firstLink(revision: Long, savedHash: String, restoring: Boolean) =
        revision == 0L && savedHash.isBlank() && !restoring

    fun dirty(hash: String, saved: String) = hash != saved

    fun fingerprint(key: ByteArray): String = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        AccountCrypto.b64url(doFinal("quern-local-sync-fingerprint-v1".toByteArray()))
    }

    fun needsPull(remote: Long, local: Long, encrypted: Boolean, verify: Boolean) =
        remote > local || (encrypted && verify)

    // A device missing the server revision must have actual local data to recover automatically.
    private fun hasData(section: String, data: JsonObject): Boolean {
        fun present(value: JsonElement?): Boolean = when (value) {
            null, JsonNull -> false
            is JsonPrimitive -> value.content.isNotBlank()
            is JsonObject -> value.values.any(::present)
            is JsonArray -> value.isNotEmpty()
        }
        fun live(name: String) = data[name]?.jsonArray?.any {
            it.jsonObject["deleted"]?.jsonPrimitive?.booleanOrNull != true
        } == true
        return when (section) {
            "addons" -> live("addons")
            "plugins" -> live("repositories")
            "progress" -> live("items")
            "secrets" -> listOf("debrid", "servers", "trakt", "profilePins").any { present(data[it]) } ||
                present(data["tmdb"]?.jsonObject?.get("apiKey"))
            else -> false
        }
    }

    // All rows have already been fetched. Any exception (including a CAS conflict)
    // leaves the previous fingerprint intact, so retry also reads completed writes.
    suspend fun reconcile(
        rows: List<RemoteRow>, key: ByteArray, previous: String, signedInAt: Long,
        restoring: Boolean, local: suspend (String) -> JsonObject,
        revision: (String) -> Long, incompleteAddons: () -> Boolean,
        generation: Long, confirmed: FreshStartOffer?, offer: (FreshStartOffer?) -> Unit,
        apply: suspend (RemoteRow, JsonObject) -> Unit,
        replace: suspend (RemoteRow, JsonObject) -> Unit,
        checkpoint: (String) -> Unit
    ): Boolean {
        val current = fingerprint(key)
        val unreadable = mutableListOf<RemoteRow>()
        // Verify every ciphertext, including rows that were applied before an interruption.
        // A blank hash means a merge is dirty, not that the revision needs to be applied again.
        for (row in rows) {
            require(row.encrypted && row.revision > 0)
            val plain = AccountCrypto.decrypt(requireNotNull(row.payload), key)
            if (plain == null) {
                unreadable += row
            } else if (restoring || revision(row.section) != row.revision ||
                (row.section == "addons" && incompleteAddons())) {
                apply(row, Json.parseToJsonElement(plain).jsonObject)
            }
        }

        // A newer or undated row could belong to a newer password. Never authorize a reset here.
        if (unreadable.any { it.updatedAtMs !in 1 until signedInAt }) {
            offer(null)
            return false
        }
        val remaining = unreadable.associate { it.section to it.revision }.toMutableMap()
        val approved = confirmed != null && generation == confirmed.generation &&
            remaining == confirmed.revisions
        val changed = confirmed == null && !restoring && previous.isNotBlank() && previous != current
        for (row in unreadable) {
            if (!approved && !changed) break
            val copy = local(row.section)
            if (approved || revision(row.section) == row.revision || hasData(row.section, copy)) {
                replace(row, copy)
                remaining.remove(row.section)
            }
        }
        if (remaining.isNotEmpty()) {
            offer(FreshStartOffer(generation, remaining))
            return false
        }
        checkpoint(current)
        offer(null)
        return true
    }
}
