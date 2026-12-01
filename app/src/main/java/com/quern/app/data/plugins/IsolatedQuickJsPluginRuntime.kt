package com.quern.app.data.plugins

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call

/**
 * [PluginJsRuntime] implementation that runs untrusted plugin scripts inside the isolated
 * `:plugin` [PluginSandboxService] process (`isolatedProcess="true"`).
 *
 * - Lazily binds `:plugin` on first [evaluateStreams] call (zero cost at app startup or on Home).
 * - Enforces [timeoutMs] (default 6 s): on timeout, cancels in-flight OkHttp calls, kills `:plugin`
 *   via [IPluginSandboxService.terminateProcess] + unbind, and cleanly spawns a fresh `:plugin`
 *   process on the next invocation.
 * - Routes every `quernFetch` call through a per-invocation [PluginFetchBridge] in the main process
 *   and streams response bytes (up to 2 MB) over a `ParcelFileDescriptor` pipe.
 */
class IsolatedQuickJsPluginRuntime(
    context: Context,
    private val callFactory: Call.Factory = PluginFetchBridge.defaultClient()
) : PluginJsRuntime {

    private val appContext: Context = context.applicationContext
    private val bindMutex = Mutex()
    private val pipeWriterExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "quern-plugin-pipe").apply { isDaemon = true }
    }

    @Volatile private var service: IPluginSandboxService? = null
    @Volatile private var serviceConnection: ServiceConnection? = null
    @Volatile private var deathRecipient: IBinder.DeathRecipient? = null
    @Volatile private var boundPid: Int = -1
    @Volatile private var closed: Boolean = false

    private val activeInvocations = ConcurrentHashMap<String, InvocationState>()

    private class InvocationState(
        val fetchBridge: PluginFetchBridge,
        val deferred: CompletableDeferred<RawSandboxOutcome>,
        val logCount: AtomicInteger = AtomicInteger(0)
    )

    private sealed interface RawSandboxOutcome {
        data class Success(val resultJson: String) : RawSandboxOutcome
        data class Error(val code: String, val message: String) : RawSandboxOutcome
        data object ProcessDied : RawSandboxOutcome
    }

    private val hostCallback = object : IPluginHostCallback.Stub() {
        override fun fetch(
            invocationId: String,
            url: String,
            method: String?,
            headersJson: String?,
            body: String?
        ): ParcelFileDescriptor {
            val state = activeInvocations[invocationId]
            val responseJson = if (state == null) {
                """{"ok":false,"status":0,"error":"Invocation is no longer active"}"""
            } else {
                state.fetchBridge.fetchJson(
                    url = url,
                    method = method,
                    headersJson = headersJson,
                    body = body
                )
            }
            return writeUtf8ToPipe(responseJson)
        }

        override fun log(invocationId: String, level: String?, message: String?) {
            val state = activeInvocations[invocationId] ?: return
            if (state.logCount.incrementAndGet() > MAX_LOGS_PER_INVOCATION) return
            // Strip URLs/tokens in logs per security model; keep only short diagnostic text.
            val clean = message.orEmpty()
                .replace(Regex("https?://\\S+"), "[url]")
                .take(160)
            Log.d(TAG, "[${level?.take(8) ?: "info"}] $clean")
        }
    }

    private val resultCallback = object : IPluginResultCallback.Stub() {
        override fun onSuccess(invocationId: String, resultJson: String) {
            activeInvocations[invocationId]?.deferred?.complete(
                RawSandboxOutcome.Success(resultJson)
            )
        }

        override fun onError(invocationId: String, errorCode: String, message: String) {
            activeInvocations[invocationId]?.deferred?.complete(
                RawSandboxOutcome.Error(errorCode, message)
            )
        }
    }

    override suspend fun evaluateStreams(
        script: String,
        declaredHosts: List<String>,
        request: PluginStreamRequest,
        timeoutMs: Long
    ): PluginExecutionResult = withContext(Dispatchers.IO) {
        val sandbox = ensureBound()
            ?: return@withContext PluginExecutionResult.Failed(
                errorCode = "SANDBOX_BIND_FAILED",
                message = "Could not bind isolated :plugin service"
            )

        val pid = boundPid
        val invocationId = UUID.randomUUID().toString()
        val fetchBridge = PluginFetchBridge(
            declaredHosts = declaredHosts,
            callFactory = callFactory
        )
        val deferred = CompletableDeferred<RawSandboxOutcome>()
        activeInvocations[invocationId] = InvocationState(fetchBridge, deferred)

        val startedNanos = System.nanoTime()
        try {
            val requestJson = json.encodeToString(request)
            runCatching {
                sandbox.evaluate(invocationId, script, requestJson, hostCallback, resultCallback)
            }.onFailure { err ->
                killAndUnbindLocked()
                return@withContext PluginExecutionResult.Failed(
                    errorCode = "IPC_SEND_FAILED",
                    message = err.message ?: "IPC failure",
                    sandboxPid = pid
                )
            }
            val outcome = withTimeoutOrNull(timeoutMs) { deferred.await() }
            val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L

            when (outcome) {
                null -> {
                    // Timeout expired (e.g. while(true){}): abort fetches and kill `:plugin` immediately.
                    fetchBridge.cancelAll()
                    killAndUnbindLocked()
                    PluginExecutionResult.TimedOut(elapsedMs = elapsedMs, sandboxPid = pid)
                }
                is RawSandboxOutcome.Success -> {
                    val sanitized = PluginOutputSanitizer.sanitize(outcome.resultJson)
                    PluginExecutionResult.Success(streams = sanitized, sandboxPid = pid)
                }
                is RawSandboxOutcome.Error -> {
                    PluginExecutionResult.Failed(
                        errorCode = outcome.code,
                        message = outcome.message,
                        sandboxPid = pid
                    )
                }
                RawSandboxOutcome.ProcessDied -> {
                    PluginExecutionResult.Failed(
                        errorCode = "SANDBOX_CRASHED",
                        message = "Plugin sandbox process terminated unexpectedly",
                        sandboxPid = pid
                    )
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            // QuickJS cannot be interrupted, so an abandoned invocation must not keep running
            // inside `:plugin`: kill the process (next call spawns a fresh one).
            fetchBridge.cancelAll()
            killAndUnbindNow()
            throw cancelled
        } finally {
            activeInvocations.remove(invocationId)?.fetchBridge?.cancelAll()
        }
    }

    override fun close() {
        closed = true
        for ((_, state) in activeInvocations) {
            state.fetchBridge.cancelAll()
            state.deferred.complete(RawSandboxOutcome.ProcessDied)
        }
        activeInvocations.clear()
        killAndUnbindNow()
    }

    private suspend fun ensureBound(): IPluginSandboxService? = bindMutex.withLock {
        if (closed) return@withLock null
        val existing = service
        if (existing != null && existing.asBinder().isBinderAlive) {
            return@withLock existing
        }
        unbindOnly()

        val connected = CompletableDeferred<IPluginSandboxService?>()
        lateinit var conn: ServiceConnection
        conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val svc = IPluginSandboxService.Stub.asInterface(binder)
                if (closed || serviceConnection !== conn) {
                    runCatching { svc?.terminateProcess() }
                    runCatching { appContext.unbindService(conn) }
                    if (!connected.isCompleted) connected.complete(null)
                    return
                }
                if (svc != null && binder != null) {
                    val recipient = IBinder.DeathRecipient { handleSandboxDeath() }
                    runCatching { binder.linkToDeath(recipient, 0) }
                    deathRecipient = recipient
                    service = svc
                    boundPid = runCatching { svc.pid }.getOrDefault(-1)
                }
                if (!connected.isCompleted) connected.complete(svc)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                handleSandboxDeath()
            }

            override fun onBindingDied(name: ComponentName?) {
                handleSandboxDeath()
                if (!connected.isCompleted) connected.complete(null)
            }

            override fun onNullBinding(name: ComponentName?) {
                if (!connected.isCompleted) connected.complete(null)
            }
        }

        serviceConnection = conn
        val intent = Intent(appContext, PluginSandboxService::class.java)
        val bound = runCatching {
            appContext.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)

        if (!bound) {
            serviceConnection = null
            return@withLock null
        }

        val svc = withTimeoutOrNull(BIND_TIMEOUT_MS) { connected.await() }
        if (svc == null) {
            unbindOnly()
        }
        svc
    }

    private fun handleSandboxDeath() {
        service = null
        boundPid = -1
        for ((_, state) in activeInvocations) {
            state.fetchBridge.cancelAll()
            state.deferred.complete(RawSandboxOutcome.ProcessDied)
        }
    }

    private suspend fun killAndUnbindLocked() = bindMutex.withLock {
        killAndUnbindNow()
    }

    private fun killAndUnbindNow() {
        val svc = service
        service = null
        boundPid = -1
        if (svc != null) {
            runCatching {
                deathRecipient?.let { svc.asBinder().unlinkToDeath(it, 0) }
            }
            deathRecipient = null
            runCatching { svc.terminateProcess() }
        }
        unbindOnly()
    }

    private fun unbindOnly() {
        val conn = serviceConnection
        serviceConnection = null
        if (conn != null) {
            runCatching { appContext.unbindService(conn) }
        }
    }

    private fun writeUtf8ToPipe(content: String): ParcelFileDescriptor {
        val pipe = ParcelFileDescriptor.createPipe()
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        val bytes = content.toByteArray(Charsets.UTF_8)
        pipeWriterExecutor.execute {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                    out.write(bytes)
                    out.flush()
                }
            }
        }
        return readEnd
    }

    companion object {
        private const val TAG = "QuernPluginRuntime"
        private const val BIND_TIMEOUT_MS = 5_000L
        private const val MAX_LOGS_PER_INVOCATION = 20

        private val json = Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        }
    }
}
