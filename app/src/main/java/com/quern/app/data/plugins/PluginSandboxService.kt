package com.quern.app.data.plugins

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.AsyncFunctionBinding
import com.dokar.quickjs.binding.FunctionBinding
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Bound Service running inside `android:process=":plugin"` with `android:isolatedProcess="true"`.
 *
 * Holds zero network or filesystem permissions: every `quernFetch` call crosses Binder AIDL to
 * the main process's [PluginFetchBridge] and streams the response body through a pipe.
 * When the main process triggers [IPluginSandboxService.terminateProcess] (e.g. on a 6 s timeout
 * caused by `while(true){}`), the Binder pool thread calls `Process.killProcess(Process.myPid())`
 * immediately, reclaiming all QuickJS native memory.
 */
class PluginSandboxService : Service() {

    private val jsExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "quern-plugin-js").apply { isDaemon = true }
    }
    private val jsDispatcher = jsExecutor.asCoroutineDispatcher()
    private val serviceScope = CoroutineScope(SupervisorJob() + jsDispatcher)

    private val binder = object : IPluginSandboxService.Stub() {
        override fun getPid(): Int = Process.myPid()

        override fun evaluate(
            invocationId: String,
            script: String,
            requestJson: String,
            hostCallback: IPluginHostCallback,
            resultCallback: IPluginResultCallback
        ) {
            serviceScope.launch {
                runPluginEvaluation(
                    invocationId = invocationId,
                    script = script,
                    requestJson = requestJson,
                    hostCallback = hostCallback,
                    resultCallback = resultCallback
                )
            }
        }

        override fun terminateProcess() {
            // Runs on a Binder pool thread — succeeds even while jsExecutor is pegged in while(true){}.
            Process.killProcess(Process.myPid())
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        serviceScope.cancel()
        jsExecutor.shutdownNow()
        super.onDestroy()
    }

    private suspend fun runPluginEvaluation(
        invocationId: String,
        script: String,
        requestJson: String,
        hostCallback: IPluginHostCallback,
        resultCallback: IPluginResultCallback
    ) {
        val quickJs = runCatching {
            QuickJs.create(jobDispatcher = Dispatchers.IO).apply {
                memoryLimit = PluginJsRuntime.DEFAULT_MEMORY_LIMIT_BYTES
                maxStackSize = PluginJsRuntime.DEFAULT_MAX_STACK_BYTES
            }
        }.getOrElse { err ->
            safeOnError(resultCallback, invocationId, "RUNTIME_INIT_FAILED", err.message ?: "Init failed")
            return
        }

        try {
            quickJs.defineBinding(
                name = "__quernFetchRaw",
                binding = AsyncFunctionBinding<String> { args ->
                    val url = args.getOrNull(0)?.toString().orEmpty()
                    val method = args.getOrNull(1)?.toString() ?: "GET"
                    val headersJson = args.getOrNull(2)?.toString() ?: "{}"
                    val body = args.getOrNull(3)?.toString()
                    withContext(Dispatchers.IO) {
                        val pfd = hostCallback.fetch(invocationId, url, method, headersJson, body)
                        readPipeUtf8(pfd)
                    }
                }
            )

            quickJs.defineBinding(
                name = "quernLog",
                binding = FunctionBinding<Unit> { args ->
                    val level = args.getOrNull(0)?.toString()?.take(16) ?: "info"
                    val message = args.getOrNull(1)?.toString()?.take(256).orEmpty()
                    runCatching { hostCallback.log(invocationId, level, message) }
                }
            )

            val resultDeferred = CompletableDeferred<Result<String>>()
            quickJs.defineBinding(
                name = "__quernResolve",
                binding = FunctionBinding<Unit> { args ->
                    val payload = args.getOrNull(0)?.toString() ?: """{"streams":[]}"""
                    resultDeferred.complete(Result.success(payload))
                }
            )
            quickJs.defineBinding(
                name = "__quernReject",
                binding = FunctionBinding<Unit> { args ->
                    val err = args.getOrNull(0)?.toString() ?: "Plugin error"
                    resultDeferred.complete(Result.failure(RuntimeException(err)))
                }
            )

            // Bootstrap zero-privilege shim and evaluate plugin + getStreams(request).
            quickJs.evaluate<Any?>(BOOTSTRAP_SHIM_JS, "quern_bootstrap.js")
            quickJs.evaluate<Any?>(script, "plugin.js")

            val escapedRequestLiteral = Json.encodeToString(requestJson)
            val invokeJs = """
                (async function() {
                    try {
                        const req = JSON.parse($escapedRequestLiteral);
                        const fn = (globalThis.quernPlugin && typeof globalThis.quernPlugin.getStreams === 'function')
                            ? globalThis.quernPlugin.getStreams
                            : (typeof globalThis.getStreams === 'function' ? globalThis.getStreams : null);
                        if (!fn) {
                            throw new Error('Plugin does not define getStreams(request)');
                        }
                        const out = await fn(req);
                        __quernResolve(JSON.stringify(out == null ? { streams: [] } : out));
                    } catch (e) {
                        __quernReject(String(e && e.message ? e.message : e));
                    }
                })();
            """.trimIndent()

            quickJs.evaluate<Any?>(invokeJs, "quern_invoke.js")
            val outcome = resultDeferred.await()
            outcome.fold(
                onSuccess = { jsonOut ->
                    runCatching { resultCallback.onSuccess(invocationId, jsonOut) }
                },
                onFailure = { err ->
                    safeOnError(resultCallback, invocationId, "JS_ERROR", err.message ?: "Plugin error")
                }
            )
        } catch (t: Throwable) {
            safeOnError(
                resultCallback,
                invocationId,
                "JS_ERROR",
                t.message ?: t.javaClass.simpleName
            )
        } finally {
            runCatching { quickJs.close() }
        }
    }

    private fun readPipeUtf8(pfd: ParcelFileDescriptor?): String {
        if (pfd == null) {
            return """{"ok":false,"status":0,"error":"Host returned null fetch pipe"}"""
        }
        return pfd.use { descriptor ->
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                val maxEnvelopeBytes = PluginFetchBridge.MAX_RESPONSE_BODY_BYTES + 65_536
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    total += read
                    if (total > maxEnvelopeBytes) {
                        return """{"ok":false,"status":0,"error":"Response pipe exceeded 2 MB limit"}"""
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray().toString(Charsets.UTF_8)
            }
        }
    }

    private fun safeOnError(
        callback: IPluginResultCallback,
        invocationId: String,
        code: String,
        message: String
    ) {
        runCatching { callback.onError(invocationId, code, message.take(512)) }
    }

    companion object {
        private val BOOTSTRAP_SHIM_JS = """
            globalThis.quernFetch = async function(url, options) {
                const opts = (options && typeof options === 'object') ? options : {};
                const method = (typeof opts.method === 'string') ? opts.method : 'GET';
                const headersJson = (opts.headers && typeof opts.headers === 'object')
                    ? JSON.stringify(opts.headers)
                    : '{}';
                const body = (typeof opts.body === 'string') ? opts.body : null;
                const raw = await __quernFetchRaw(String(url), method, headersJson, body);
                const res = JSON.parse(raw);
                if (!res.ok) {
                    throw new Error(res.error || 'quernFetch failed');
                }
                return {
                    ok: res.status >= 200 && res.status < 300,
                    status: res.status,
                    headers: res.headers || {},
                    text: async function() { return res.body || ''; },
                    json: async function() { return JSON.parse(res.body || 'null'); }
                };
            };
        """.trimIndent()
    }
}
