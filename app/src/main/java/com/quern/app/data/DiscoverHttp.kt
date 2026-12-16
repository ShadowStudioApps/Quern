package com.quern.app.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume

/** Keep cancellation attached through the body read. Never propagate credential-bearing URLs. */
internal suspend fun Call.awaitDiscoverPage(): String? = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resume(null)

        override fun onResponse(call: Call, response: Response) {
            val body = try {
                response.use { if (it.isSuccessful) it.body?.string() else null }
            } catch (_: IOException) {
                null
            }
            continuation.resume(body)
        }
    })
}
