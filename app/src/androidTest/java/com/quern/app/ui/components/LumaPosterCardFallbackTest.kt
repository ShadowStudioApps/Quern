package com.quern.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.ImageResult
import coil.request.SuccessResult
import com.quern.app.MainActivity
import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.ui.theme.QuernTheme
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Isolated UI test exercising the real [LumaPosterCard] composable and Coil's real error callback
 * using synthetic `example.com` fixtures and in-memory bitmaps (no network calls).
 */
@RunWith(AndroidJUnit4::class)
class LumaPosterCardFallbackTest {

    @After
    fun tearDown() {
        Coil.reset()
    }

    @Test
    fun posterCard_loadsFallbackOnPrimaryError_andShowsReadablePlaceholderAtSameSizeWhenAllFail() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext

        val validUrl = "https://images.example.com/valid-poster.jpg"
        val failingPrimaryUrl = "https://broken.example.com/primary-404.jpg"
        val workingFallbackUrl = "https://images.example.com/fallback-ok.jpg"
        val deadPosterUrl = "https://broken.example.com/dead-poster.jpg"
        val deadFallbackUrl = "https://broken.example.com/dead-fallback.jpg"
        val deadBackdropUrl = "https://broken.example.com/dead-backdrop.jpg"

        val requestedUrls = CopyOnWriteArrayList<String>()
        val succeededUrls = CopyOnWriteArrayList<String>()

        fun makeSolidDrawable(colorInt: Int): BitmapDrawable {
            val bmp = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(colorInt)
            return BitmapDrawable(appContext.resources, bmp)
        }

        val fakeLoader = ImageLoader.Builder(appContext)
            .components {
                add(
                    Interceptor { chain ->
                        val url = chain.request.data.toString()
                        requestedUrls += url
                        when (url) {
                            validUrl -> {
                                succeededUrls += url
                                SuccessResult(
                                    drawable = makeSolidDrawable(AndroidColor.rgb(16, 185, 129)),
                                    request = chain.request,
                                    dataSource = DataSource.NETWORK
                                )
                            }
                            workingFallbackUrl -> {
                                succeededUrls += url
                                SuccessResult(
                                    drawable = makeSolidDrawable(AndroidColor.rgb(37, 99, 235)),
                                    request = chain.request,
                                    dataSource = DataSource.NETWORK
                                )
                            }
                            else -> ErrorResult(
                                drawable = null,
                                request = chain.request,
                                throwable = IOException("Simulated HTTP 404 for $url")
                            )
                        } as ImageResult
                    }
                )
            }
            .build()

        Coil.setImageLoader(fakeLoader)

        val validItem = MediaItem(
            id = "synth_valid",
            title = "Valid Poster Title",
            type = MediaType.MOVIE,
            posterUrl = validUrl,
            origin = SourceOrigin.TMDB
        )
        val fallbackItem = MediaItem(
            id = "synth_fallback",
            title = "Fallback Loaded Title",
            type = MediaType.MOVIE,
            posterUrl = failingPrimaryUrl,
            origin = SourceOrigin.ADDON
        )
        val allFailItem = MediaItem(
            id = "synth_all_fail",
            title = "Synthetic Placeholder Title",
            type = MediaType.MOVIE,
            posterUrl = deadPosterUrl,
            backdropUrl = deadBackdropUrl,
            origin = SourceOrigin.ADDON
        )

        val sizeValid = AtomicReference(IntSize.Zero)
        val sizeFallback = AtomicReference(IntSize.Zero)
        val sizeAllFail = AtomicReference(IntSize.Zero)
        val boundsValid = AtomicReference(Rect.Zero)
        val boundsFallback = AtomicReference(Rect.Zero)
        val boundsAllFail = AtomicReference(Rect.Zero)
        val composeViewRef = AtomicReference<ComposeView?>(null)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val cv = ComposeView(activity).apply {
                    setContent {
                        QuernTheme {
                            Row(
                                modifier = Modifier
                                    .background(Color(0xFF0A0E16))
                                    .padding(24.dp),
                                horizontalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                LumaPosterCard(
                                    item = validItem,
                                    cardShape = CardShapePreset.PORTRAIT,
                                    showPosterLabels = false,
                                    onClick = {},
                                    modifier = Modifier.onGloballyPositioned {
                                        sizeValid.set(it.size)
                                        boundsValid.set(it.boundsInRoot())
                                    }
                                )
                                LumaPosterCard(
                                    item = fallbackItem,
                                    cardShape = CardShapePreset.PORTRAIT,
                                    showPosterLabels = false,
                                    fallbackPosterUrl = workingFallbackUrl,
                                    onClick = {},
                                    modifier = Modifier.onGloballyPositioned {
                                        sizeFallback.set(it.size)
                                        boundsFallback.set(it.boundsInRoot())
                                    }
                                )
                                LumaPosterCard(
                                    item = allFailItem,
                                    cardShape = CardShapePreset.PORTRAIT,
                                    showPosterLabels = false,
                                    fallbackPosterUrl = deadFallbackUrl,
                                    onClick = {},
                                    modifier = Modifier.onGloballyPositioned {
                                        sizeAllFail.set(it.size)
                                        boundsAllFail.set(it.boundsInRoot())
                                    }
                                )
                            }
                        }
                    }
                }
                composeViewRef.set(cv)
                activity.setContentView(cv)
            }

            // Wait up to 6s for Coil requests + onError retries + Compose recomposition to settle.
            val deadline = System.currentTimeMillis() + 6_000L
            while (System.currentTimeMillis() < deadline) {
                val allSeen = validUrl in succeededUrls &&
                    failingPrimaryUrl in requestedUrls &&
                    workingFallbackUrl in succeededUrls &&
                    deadPosterUrl in requestedUrls &&
                    deadFallbackUrl in requestedUrls &&
                    deadBackdropUrl in requestedUrls &&
                    sizeValid.get().width > 0 &&
                    sizeFallback.get().width > 0 &&
                    sizeAllFail.get().width > 0
                if (allSeen) break
                Thread.sleep(100L)
            }
            // Allow one extra frame after final onError for placeholder text draw.
            Thread.sleep(400L)

            // 1. Confirm primary failure triggered Coil's error callback and loaded the working fallback.
            val diag = "requested=$requestedUrls succeeded=$succeededUrls sizes=(${sizeValid.get()}, ${sizeFallback.get()}, ${sizeAllFail.get()})"
            assertTrue("Expected primary URL to be attempted ($diag)", failingPrimaryUrl in requestedUrls)
            assertTrue("Expected working fallback URL to load after primary error ($diag)", workingFallbackUrl in succeededUrls)
            assertTrue(
                "Primary URL must be attempted before fallback",
                requestedUrls.indexOf(failingPrimaryUrl) < requestedUrls.indexOf(workingFallbackUrl)
            )

            // 2. Confirm all candidates on Card 3 were attempted in order: poster -> fallback -> backdrop.
            assertTrue("Expected dead poster attempt", deadPosterUrl in requestedUrls)
            assertTrue("Expected dead fallback attempt", deadFallbackUrl in requestedUrls)
            assertTrue("Expected dead backdrop attempt", deadBackdropUrl in requestedUrls)
            assertTrue(requestedUrls.indexOf(deadPosterUrl) < requestedUrls.indexOf(deadFallbackUrl))
            assertTrue(requestedUrls.indexOf(deadFallbackUrl) < requestedUrls.indexOf(deadBackdropUrl))

            // 3. Confirm all three cards kept the exact same width and height.
            val s1 = sizeValid.get()
            val s2 = sizeFallback.get()
            val s3 = sizeAllFail.get()
            assertTrue("Valid card must have non-zero size: $s1", s1.width > 0 && s1.height > 0)
            assertEquals("Fallback card must match valid card size", s1, s2)
            assertEquals("All-failed placeholder card must match valid card size", s1, s3)

            // 4. Verify rendered pixels across all three cards:
            //    - Card 1 painted the green valid bitmap
            //    - Card 2 painted the blue fallback bitmap after primary error
            //    - Card 3 painted readable bright white placeholder text on its dark background
            scenario.onActivity {
                val cv = composeViewRef.get()!!
                assertTrue("ComposeView must be laid out", cv.width > 0 && cv.height > 0)
                val bmp = Bitmap.createBitmap(cv.width, cv.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                cv.draw(canvas)

                val outFile = File(appContext.externalCacheDir ?: appContext.cacheDir, "luma_poster_card_ui_check.png")
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }

                // Card 1 center pixel should be emerald green (16, 185, 129)
                val r1 = boundsValid.get()
                val c1Px = bmp.getPixel(((r1.left + r1.right) / 2f).toInt(), ((r1.top + r1.bottom) / 2f).toInt())
                assertTrue(
                    "Valid card should render green bitmap",
                    AndroidColor.green(c1Px) > 150 && AndroidColor.red(c1Px) < 60
                )

                // Card 2 center pixel should be fallback blue (37, 99, 235)
                val r2 = boundsFallback.get()
                val c2Px = bmp.getPixel(((r2.left + r2.right) / 2f).toInt(), ((r2.top + r2.bottom) / 2f).toInt())
                assertTrue(
                    "Fallback card should render blue fallback bitmap after primary error",
                    AndroidColor.blue(c2Px) > 180 && AndroidColor.red(c2Px) < 80
                )

                // Card 3 bounds should contain readable bright white title pixels on dark card background
                val rect = boundsAllFail.get()
                val left = rect.left.toInt().coerceIn(0, bmp.width - 1)
                val right = rect.right.toInt().coerceIn(left + 1, bmp.width)
                val top = rect.top.toInt().coerceIn(0, bmp.height - 1)
                val bottom = rect.bottom.toInt().coerceIn(top + 1, bmp.height)
                var brightPixels = 0
                var darkPixels = 0
                for (y in top until bottom step 2) {
                    for (x in left until right step 2) {
                        val px = bmp.getPixel(x, y)
                        val lum = (AndroidColor.red(px) + AndroidColor.green(px) + AndroidColor.blue(px)) / 3
                        if (lum > 180) brightPixels++ else if (lum < 60) darkPixels++
                    }
                }
                assertNotEquals("Placeholder card should contain readable bright title text pixels", 0, brightPixels)
                assertNotEquals("Placeholder card should have dark background pixels", 0, darkPixels)
            }
        }
    }
}
