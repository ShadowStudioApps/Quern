package com.quern.app.data.local

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts sensitive API keys and server credentials using Android Keystore AES-256-GCM.
 * Caches the Keystore SecretKey and decrypted entries in memory to avoid repeated Binder IPC.
 */
class SecureVault(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("quern_secure_vault", Context.MODE_PRIVATE)

    @Volatile
    private var cachedKey: SecretKey? = null
    private val keyLock = Any()
    private val valueCache = ConcurrentHashMap<String, String>()

    private fun getOrCreateKey(): SecretKey? {
        cachedKey?.let { return it }
        return synchronized(keyLock) {
            cachedKey?.let { return it }
            runCatching {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                (keyStore.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
                    val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                    val spec = KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                    keyGenerator.init(spec)
                    keyGenerator.generateKey()
                }
            }.getOrNull()?.also { cachedKey = it }
        }
    }

    private fun encrypt(value: String, secretKey: SecretKey): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        "ENC:$ivB64:$dataB64"
    }.getOrNull()

    private val _changes = MutableSharedFlow<String>(extraBufferCapacity = 64)
    /** Emits the name (never the value) of every key that was written or removed. */
    val changes: SharedFlow<String> = _changes.asSharedFlow()

    @Synchronized
    fun putString(key: String, value: String) {
        if (value.isBlank()) {
            valueCache.remove(key)
            prefs.edit().remove(key).apply()
            _changes.tryEmit(key)
            return
        }
        val secretKey = getOrCreateKey()
        val encrypted = secretKey?.let { encrypt(value, it) }
        if (encrypted == null) {
            Log.e(TAG, "Keystore encryption failed; refusing to persist plaintext")
            return
        }
        valueCache[key] = value
        prefs.edit().putString(key, encrypted).apply()
        _changes.tryEmit(key)
    }

    @Synchronized
    fun getString(key: String, default: String = ""): String {
        valueCache[key]?.let { return it }
        val raw = prefs.getString(key, null) ?: return default
        if (raw.startsWith("RAW:")) {
            val legacy = raw.removePrefix("RAW:")
            valueCache[key] = legacy
            // Opportunistically migrate legacy plaintext entries to AES-GCM once Keystore is ready
            getOrCreateKey()?.let { sk ->
                encrypt(legacy, sk)?.let { enc ->
                    prefs.edit().putString(key, enc).apply()
                }
            }
            return legacy
        }
        if (!raw.startsWith("ENC:")) {
            valueCache[key] = raw
            // Opportunistically encrypt unrecognized legacy plaintext entries once Keystore is ready
            getOrCreateKey()?.let { sk ->
                encrypt(raw, sk)?.let { enc ->
                    prefs.edit().putString(key, enc).apply()
                }
            }
            return raw
        }

        val parts = raw.split(":")
        if (parts.size != 3) return default
        val secretKey = getOrCreateKey() ?: return default
        return runCatching {
            val iv = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipherText = Base64.decode(parts[2], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }.getOrNull()?.also { valueCache[key] = it } ?: default
    }

    @Synchronized
    fun remove(key: String) {
        valueCache.remove(key)
        prefs.edit().remove(key).apply()
        _changes.tryEmit(key)
    }

    /** Persist related encrypted values together before reporting a session change. */
    @Synchronized
    fun commitStrings(values: Map<String, String>) {
        val edit = prefs.edit()
        for ((key, value) in values) {
            if (value.isBlank()) {
                edit.remove(key)
            } else {
                val encrypted = getOrCreateKey()?.let { encrypt(value, it) }
                    ?: throw IOException("Could not encrypt vault entry")
                edit.putString(key, encrypted)
            }
        }
        if (!edit.commit()) throw IOException("Could not persist vault entries")
        values.forEach { (key, _) ->
            valueCache.remove(key)
            _changes.tryEmit(key)
        }
    }

    /** A local restore keeps the current account session and optimistic sync revisions. */
    @Synchronized
    internal fun clearForBackupReplace() {
        commitStrings(prefs.all.keys.filterNot {
            it.startsWith("acct_") || it.startsWith("sync_rev_") || it == "sync_user" || it == "backup_replace_pending"
        }.associateWith { "" })
    }

    @Synchronized
    fun commitRemoveExcept(keep: Set<String>) {
        commitStrings(prefs.all.keys.filterNot(keep::contains).associateWith { "" })
    }

    companion object {
        private const val TAG = "SecureVault"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "quern_vault_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
