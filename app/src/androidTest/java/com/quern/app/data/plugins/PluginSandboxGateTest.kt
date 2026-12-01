package com.quern.app.data.plugins

import android.os.Process
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quern.app.domain.model.MediaType
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Mandatory C2.2 instrumented gate test on real Android TV hardware:
 * 1. Runs a normal plugin in the isolated `:plugin` process and records PID1.
 * 2. Runs `while(true){}` and proves it is killed at the 6 s limit while the main app stays responsive.
 * 3. Runs another valid plugin and proves a fresh `:plugin` process (PID2 != PID1) starts cleanly.
 * 4. Verifies `quernFetch` blocks SSRF / undeclared hosts from inside `:plugin`.
 */
@RunWith(AndroidJUnit4::class)
class PluginSandboxGateTest {

    private val sampleRequest = PluginStreamRequest.forMedia(
        type = MediaType.MOVIE,
        tmdbId = 1396,
        imdbId = "tt0903747",
        title = "Example Title",
        year = 2024
    )

    private val validPluginScript = """
        globalThis.quernPlugin = {
            version: 1,
            async getStreams(req) {
                return {
                    streams: [
                        {
                            title: req.title + " 1080p",
                            url: "https://cdn.example.com/video/example.m3u8",
                            quality: "1080p",
                            headers: { "Referer": "https://example.com/" }
                        }
                    ]
                };
            }
        };
    """.trimIndent()

    @Test
    fun infiniteLoop_isKilledAt6s_mainAppStaysResponsive_andNextCallSpawnsFreshProcess(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = IsolatedQuickJsPluginRuntime(context)
        val mainPid = Process.myPid()

        try {
            // 1. Normal plugin invocation in isolated `:plugin` process
            val first = runtime.evaluateStreams(
                script = validPluginScript,
                declaredHosts = listOf("api.example.com", "cdn.example.com"),
                request = sampleRequest
            )
            assertTrue("Expected Success on first run, got $first", first is PluginExecutionResult.Success)
            val firstSuccess = first as PluginExecutionResult.Success
            assertEquals(1, firstSuccess.streams.size)
            assertEquals("https://cdn.example.com/video/example.m3u8", firstSuccess.streams.single().url)
            assertTrue("Expected valid sandbox PID", firstSuccess.sandboxPid > 0)
            assertNotEquals("Sandbox must run in a separate process", mainPid, firstSuccess.sandboxPid)
            Log.i(TAG, "GATE_STEP_1 mainPid=$mainPid sandboxPid1=${firstSuccess.sandboxPid}")

            // 2. Infinite loop `while(true){}` must be killed at ~6 s while host stays responsive
            val ticks = AtomicInteger(0)
            val heartbeat = launch(Dispatchers.Default) {
                repeat(80) {
                    ticks.incrementAndGet()
                    delay(50)
                }
            }

            val infiniteLoopScript = """
                globalThis.quernPlugin = {
                    version: 1,
                    async getStreams(req) {
                        while (true) {}
                    }
                };
            """.trimIndent()

            val startedNanos = System.nanoTime()
            val timedOut = runtime.evaluateStreams(
                script = infiniteLoopScript,
                declaredHosts = listOf("api.example.com"),
                request = sampleRequest,
                timeoutMs = PluginJsRuntime.DEFAULT_TIMEOUT_MS
            )
            val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L
            heartbeat.cancel()

            assertTrue("Expected TimedOut, got $timedOut", timedOut is PluginExecutionResult.TimedOut)
            assertTrue(
                "Expected 6 s timeout kill, actual elapsed=${elapsedMs}ms",
                elapsedMs in 5_500L..8_500L
            )
            assertTrue(
                "Expected main process to remain responsive during while(true){} (ticks=${ticks.get()})",
                ticks.get() >= 25
            )
            Log.i(TAG, "GATE_STEP_2 killedPid=${(timedOut as PluginExecutionResult.TimedOut).sandboxPid} elapsedMs=$elapsedMs ticks=${ticks.get()}")

            // 3. Next call must spawn a fresh `:plugin` process (new PID) and succeed
            val second = runtime.evaluateStreams(
                script = validPluginScript,
                declaredHosts = listOf("api.example.com", "cdn.example.com"),
                request = sampleRequest
            )
            assertTrue("Expected Success after recovery, got $second", second is PluginExecutionResult.Success)
            val secondSuccess = second as PluginExecutionResult.Success
            assertEquals(1, secondSuccess.streams.size)
            assertTrue("Expected valid fresh sandbox PID", secondSuccess.sandboxPid > 0)
            assertNotEquals("Expected fresh :plugin PID after kill", firstSuccess.sandboxPid, secondSuccess.sandboxPid)
            assertNotEquals("Sandbox must not run in main process", mainPid, secondSuccess.sandboxPid)
            Log.i(TAG, "GATE_STEP_3 freshSandboxPid2=${secondSuccess.sandboxPid}")

            // 4. SSRF / undeclared host fetch from inside `:plugin` must be rejected by main process
            val ssrfScript = """
                globalThis.quernPlugin = {
                    version: 1,
                    async getStreams(req) {
                        let blockedLan = false;
                        let blockedHost = false;
                        try {
                            await quernFetch("https://127.0.0.1/secret");
                        } catch (e) {
                            blockedLan = true;
                        }
                        try {
                            await quernFetch("https://other.example.com/secret");
                        } catch (e) {
                            blockedHost = true;
                        }
                        if (!blockedLan || !blockedHost) {
                            throw new Error("SSRF guard did not block fetch");
                        }
                        return { streams: [] };
                    }
                };
            """.trimIndent()
            val ssrfCheck = runtime.evaluateStreams(
                script = ssrfScript,
                declaredHosts = listOf("api.example.com"),
                request = sampleRequest
            )
            assertTrue("Expected SSRF check to pass cleanly, got $ssrfCheck", ssrfCheck is PluginExecutionResult.Success)
            Log.i(TAG, "GATE_STEP_4 ssrfGuardPassed=true")
        } finally {
            runtime.close()
        }
    }

    companion object {
        private const val TAG = "PluginSandboxGateTest"
    }
}
