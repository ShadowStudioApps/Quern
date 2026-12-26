package com.quern.app.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume

/** Keep cancellation attached through the body read. Never propagate credential-bearing URLs. */
internal suspend fun Call.awaitBodyString(): String? = suspendCancellableCoroutine { continuation ->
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

/**
 * Runs a blocking use of this call so that cancelling the coroutine also cancels the call.
 * Without it a `withTimeout` around `execute()` waits for OkHttp's own, much longer, timeouts.
 * Unlike `enqueue`, it adds no per-host queue that would eat into the caller's time budget.
 */
internal suspend fun <T> Call.cancellable(block: Call.() -> T): T = coroutineScope {
    val canceller = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            cancel()
        }
    }
    try {
        block()
    } catch (e: IOException) {
        ensureActive()
        throw e
    } finally {
        canceller.cancel()
    }
}
