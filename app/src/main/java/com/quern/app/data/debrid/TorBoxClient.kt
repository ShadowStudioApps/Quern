package com.quern.app.data.debrid

import com.quern.app.data.arrOrNull
import com.quern.app.data.asJsonObjectOrNull
import com.quern.app.data.boolOrNull
import com.quern.app.data.cancellable
import com.quern.app.data.intOrNull
import com.quern.app.data.longOrNull
import com.quern.app.data.objOrNull
import com.quern.app.data.runSuspendCatching
import com.quern.app.data.strOrEmpty
import com.quern.app.data.strOrNull
import com.quern.app.domain.model.DebridAccountStatus
import com.quern.app.domain.model.DebridCloudItem
import com.quern.app.domain.model.DebridServiceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Full TorBox v1 API client (https://api.torbox.app/v1/api).
 * Supports account validation, instant cache checking, magnet/infoHash resolution to direct HTTPS stream,
 * and browsing personal TorBox torrents, usenet, and web downloads.
 */
class TorBoxClient(
    private val httpClient: OkHttpClient,
    private val json: Json
) : DebridProvider {

    override val serviceType: DebridServiceType = DebridServiceType.TORBOX

    override suspend fun validateApiKey(apiKey: String): DebridAccountStatus = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext DebridAccountStatus(serviceType, isConnected = false)
        }
        runSuspendCatching {
            val req = Request.Builder()
                .url("$BASE_URL/user/me?settings=false")
                .header("Authorization", "Bearer $apiKey")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext DebridAccountStatus(
                        serviceType,
                        isConnected = false,
                        error = "HTTP ${resp.code}: Invalid TorBox API key"
                    )
                }
                val root = json.parseToJsonElement(body).asJsonObjectOrNull()
                    ?: return@withContext DebridAccountStatus(serviceType, isConnected = false, error = "Invalid response")
                val success = root.boolOrNull("success") == true
                if (!success) {
                    val detail = root.strOrNull("detail") ?: "Authentication failed"
                    return@withContext DebridAccountStatus(serviceType, isConnected = false, error = detail)
                }
                val data = root.objOrNull("data")
                val email = data?.strOrNull("email") ?: "TorBox User"
                val planCode = data?.intOrNull("plan") ?: 0
                val planName = when (planCode) {
                    1 -> "Essential"
                    2 -> "Pro"
                    3 -> "Standard"
                    else -> "Free / Active"
                }
                val expires = data?.strOrNull("premium_expires_at")
                DebridAccountStatus(
                    type = serviceType,
                    isConnected = true,
                    username = email,
                    plan = planName,
                    expiresAt = expires
                )
            }
        }.getOrElse { e ->
            DebridAccountStatus(serviceType, isConnected = false, error = e.message ?: "Connection failed")
        }
    }

    override suspend fun checkCachedHashes(apiKey: String, hashes: List<String>): Set<String> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank() || hashes.isEmpty()) return@withContext emptySet()
            runSuspendCatching {
                val joined = hashes.take(40).joinToString(",")
                val req = Request.Builder()
                    .url("$BASE_URL/torrents/checkcached?hash=$joined&format=list&list_files=false")
                    .header("Authorization", "Bearer $apiKey")
                    .build()
                val text = httpClient.newCall(req).cancellable {
                    execute().use { resp -> if (resp.isSuccessful) resp.body?.string().orEmpty() else null }
                } ?: return@withContext emptySet()
                val root = json.parseToJsonElement(text).asJsonObjectOrNull()
                    ?: return@withContext emptySet()
                when (val data = root["data"]) {
                    is JsonArray -> data.mapNotNull {
                        it.asJsonObjectOrNull()?.strOrNull("hash")?.lowercase()
                    }.toSet()
                    is JsonObject -> data.keys.map { it.lowercase() }.toSet()
                    else -> emptySet()
                }
            }.getOrDefault(emptySet())
        }

    override suspend fun resolveInfoHashToStreamUrl(
        apiKey: String,
        infoHash: String,
        fileIdx: Int?
    ): String? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || infoHash.isBlank()) return@withContext null
        runSuspendCatching {
            val magnet = "magnet:?xt=urn:btih:$infoHash"
            val formBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("magnet", magnet)
                .addFormDataPart("seed", "1")
                .addFormDataPart("allow_zip", "false")
                .build()

            val createReq = Request.Builder()
                .url("$BASE_URL/torrents/createtorrent")
                .header("Authorization", "Bearer $apiKey")
                .post(formBody)
                .build()

            val torrentId = httpClient.newCall(createReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                root?.objOrNull("data")?.intOrNull("torrent_id")
            } ?: return@withContext null

            val listReq = Request.Builder()
                .url("$BASE_URL/torrents/mylist?id=$torrentId&bypass_cache=true")
                .header("Authorization", "Bearer $apiKey")
                .build()

            val chosenFileId = httpClient.newCall(listReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                    ?: return@withContext null
                val dataObj = when (val data = root["data"]) {
                    is JsonObject -> data
                    is JsonArray -> data.firstOrNull()?.asJsonObjectOrNull()
                    else -> null
                } ?: return@withContext null

                val files = dataObj.arrOrNull("files").orEmpty().mapNotNull { it as? JsonObject }
                if (files.isEmpty()) return@withContext null

                val targetFile = if (fileIdx != null && fileIdx in files.indices) {
                    files[fileIdx]
                } else {
                    files.filter { isVideoName(it.strOrEmpty("name")) }
                        .maxByOrNull { it.longOrNull("size") ?: 0L }
                        ?: files.maxByOrNull { it.longOrNull("size") ?: 0L }
                }
                targetFile?.intOrNull("id")
            } ?: return@withContext null

            requestDownloadLink(apiKey, torrentId.toString(), chosenFileId.toString())
        }.getOrNull()
    }

    override suspend fun unrestrictLink(apiKey: String, link: String): String? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || link.isBlank()) return@withContext null
        runSuspendCatching {
            val formBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("link", link)
                .build()
            val req = Request.Builder()
                .url("$BASE_URL/webdl/createwebdownload")
                .header("Authorization", "Bearer $apiKey")
                .post(formBody)
                .build()
            val webId = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                root?.objOrNull("data")?.intOrNull("webdownload_id")
            } ?: return@withContext null

            val dlReq = Request.Builder()
                .url("$BASE_URL/webdl/requestdl?token=$apiKey&web_id=$webId&zip_link=false")
                .header("Authorization", "Bearer $apiKey")
                .build()
            httpClient.newCall(dlReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                root?.strOrNull("data")
            }
        }.getOrNull()
    }

    override suspend fun getCloudLibrary(apiKey: String): List<DebridCloudItem> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext emptyList()
        val items = mutableListOf<DebridCloudItem>()
        runSuspendCatching {
            val req = Request.Builder()
                .url("$BASE_URL/torrents/mylist?bypass_cache=true")
                .header("Authorization", "Bearer $apiKey")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull() ?: return@use
                val arr = root.arrOrNull("data") ?: return@use
                arr.forEach { elem ->
                    val obj = elem.asJsonObjectOrNull() ?: return@forEach
                    val torrentId = obj.strOrNull("id") ?: return@forEach
                    val name = obj.strOrNull("name") ?: "TorBox Item"
                    val size = obj.longOrNull("size")
                    val state = obj.strOrNull("download_state") ?: "ready"
                    val rawProgress = obj.strOrNull("progress")?.toDoubleOrNull()
                    val progressPct = rawProgress?.let { p ->
                        if (p <= 1.0) (p * 100.0).toInt().coerceIn(0, 100) else p.toInt().coerceIn(0, 100)
                    }
                    val files = obj.arrOrNull("files")
                    val mainFile = files?.mapNotNull { it as? JsonObject }
                        ?.filter { isVideoName(it.strOrEmpty("name")) }
                        ?.maxByOrNull { it.longOrNull("size") ?: 0L }
                        ?: files?.firstOrNull()?.asJsonObjectOrNull()
                    val fileId = mainFile?.strOrNull("id")
                    items += DebridCloudItem(
                        id = torrentId,
                        name = name,
                        service = serviceType,
                        sizeBytes = size,
                        status = state,
                        fileId = fileId,
                        progressPercent = progressPct
                    )
                }
            }
        }
        items
    }

    override suspend fun getCloudItemStreamUrl(apiKey: String, item: DebridCloudItem): String? {
        if (!item.downloadUrl.isNullOrBlank()) return item.downloadUrl
        val fileId = item.fileId ?: return null
        return requestDownloadLink(apiKey, item.id, fileId)
    }

    private suspend fun requestDownloadLink(apiKey: String, torrentId: String, fileId: String): String? =
        withContext(Dispatchers.IO) {
            runSuspendCatching {
                val dlReq = Request.Builder()
                    .url("$BASE_URL/torrents/requestdl?token=$apiKey&torrent_id=$torrentId&file_id=$fileId&zip_link=false")
                    .header("Authorization", "Bearer $apiKey")
                    .build()
                httpClient.newCall(dlReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                    root?.strOrNull("data")
                }
            }.getOrNull()
        }

    companion object {
        private const val BASE_URL = "https://api.torbox.app/v1/api"

        fun isVideoName(name: String): Boolean {
            val lower = name.lowercase()
            return lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") ||
                lower.endsWith(".mov") || lower.endsWith(".avi") || lower.endsWith(".m4v") ||
                lower.endsWith(".ts") || lower.endsWith(".m3u8")
        }
    }
}
