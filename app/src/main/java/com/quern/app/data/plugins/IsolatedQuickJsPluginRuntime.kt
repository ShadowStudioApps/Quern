package com.quern.app.data.plugins

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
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
    private val evaluationMutex = Mutex()
    private val bindingLock = Any()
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
        val deferred: CompletableDeferred<RawSandboxOutcome>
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

        override fun log(invocationId: String, level: String?, message: String?) = Unit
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
    ): PluginExecutionResult = evaluationMutex.withLock {
        evaluate(script, declaredHosts, request, timeoutMs)
    }

    private suspend fun evaluate(
        script: String,
        declaredHosts: List<String>,
        request: PluginStreamRequest,
        timeoutMs: Long
    ): PluginExecutionResult = withContext(Dispatchers.IO) {
        val startedNanos = System.nanoTime()
        val sandbox = ensureBound(minOf(BIND_TIMEOUT_MS, timeoutMs))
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

        try {
            if (closed) return@withContext PluginExecutionResult.Failed(
                errorCode = "SANDBOX_CLOSED",
                message = "Plugin sandbox is closed",
                sandboxPid = pid
            )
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
            val elapsedBeforeWait = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos)
            val outcome = withTimeoutOrNull(timeoutMs - elapsedBeforeWait) { deferred.await() }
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
        } catch (cancelled: CancellationException) {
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
        pipeWriterExecutor.shutdown()
    }

    private suspend fun ensureBound(maxWaitMs: Long): IPluginSandboxService? = bindMutex.withLock {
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
                synchronized(bindingLock) {
                    if (closed || serviceConnection !== conn) {
                        if (service?.asBinder() !== binder) runCatching { svc?.terminateProcess() }
                        connected.complete(null)
                        return
                    }
                    if (svc != null && binder != null) {
                        val recipient = IBinder.DeathRecipient { handleSandboxDeath(conn) }
                        runCatching { binder.linkToDeath(recipient, 0) }
                        deathRecipient = recipient
                        service = svc
                        boundPid = runCatching { svc.pid }.getOrDefault(-1)
                    }
                    connected.complete(svc)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                handleSandboxDeath(conn)
            }

            override fun onBindingDied(name: ComponentName?) {
                handleSandboxDeath(conn)
                connected.complete(null)
            }

            override fun onNullBinding(name: ComponentName?) {
                if (!connected.isCompleted) connected.complete(null)
            }
        }

        synchronized(bindingLock) {
            if (closed) return@withLock null
            serviceConnection = conn
            val intent = Intent(appContext, PluginSandboxService::class.java)
            val bound = runCatching {
                appContext.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
            if (!bound) {
                unbindOnly()
                return@withLock null
            }
        }

        try {
            val svc = withTimeoutOrNull(maxWaitMs) { connected.await() }
            if (svc == null) killAndUnbindNow()
            svc
        } catch (cancelled: CancellationException) {
            killAndUnbindNow()
            throw cancelled
        }
    }

    private fun handleSandboxDeath(conn: ServiceConnection) {
        synchronized(bindingLock) {
            if (serviceConnection !== conn) return
            killAndUnbindNow()
            for ((_, state) in activeInvocations) {
                state.fetchBridge.cancelAll()
                state.deferred.complete(RawSandboxOutcome.ProcessDied)
            }
        }
    }

    private suspend fun killAndUnbindLocked() = bindMutex.withLock {
        killAndUnbindNow()
    }

    private fun killAndUnbindNow() = synchronized(bindingLock) {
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

    private fun unbindOnly() = synchronized(bindingLock) {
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
        try {
            pipeWriterExecutor.execute {
                runCatching {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out -> out.write(bytes) }
                }
            }
        } catch (_: RejectedExecutionException) {
            writeEnd.close()
        }
        return readEnd
    }

    companion object {
        private const val BIND_TIMEOUT_MS = 5_000L

        private val json = Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        }
    }
}
