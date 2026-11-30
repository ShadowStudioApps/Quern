package com.quern.app.ui.components

import com.quern.app.ui.theme.qString
import com.quern.app.R
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class KeyedQrBitmap(
    val content: String,
    val bitmap: Bitmap?
)

internal fun visibleQrBitmapFor(current: KeyedQrBitmap?, requestedContent: String): Bitmap? =
    current?.takeIf { it.content == requestedContent }?.bitmap

internal class KeyedQrState(
    private val encoder: suspend (String) -> Bitmap? = { payload ->
        withContext(Dispatchers.Default) { generateQrBitmap(payload, 384) }
    }
) {
    @Volatile
    private var requestedContent: String = ""
    @Volatile
    private var rendered: KeyedQrBitmap? = null
    private var activeJob: Job? = null

    fun currentBitmap(content: String): Bitmap? = visibleQrBitmapFor(rendered, content)

    fun request(scope: CoroutineScope, content: String, onUpdate: (KeyedQrBitmap?) -> Unit = {}): Job {
        requestedContent = content
        if (rendered?.content != content) {
            rendered = null
            onUpdate(null)
        }
        activeJob?.cancel()
        val job = scope.launch {
            val bmp = encoder(content)
            if (requestedContent == content) {
                val next = KeyedQrBitmap(content, bmp)
                rendered = next
                onUpdate(next)
            }
        }
        activeJob = job
        return job
    }
}

@Composable
fun QrCodeCard(
    content: String,
    size: Dp = 156.dp,
    modifier: Modifier = Modifier
) {
    // Key state to content so a payload change immediately hides the previous QR bitmap
    // on the same composition frame while the new bitmap encodes off the main thread.
    val controller = remember { KeyedQrState() }
    var keyed by remember(content) { mutableStateOf<KeyedQrBitmap?>(null) }
    LaunchedEffect(content) {
        controller.request(this, content) { keyed = it }.join()
    }
    val bmp = visibleQrBitmapFor(keyed, content)
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = qString(R.string.a11y_qr_code),
                modifier = Modifier.size(size - 20.dp)
            )
        }
    }
}

private fun generateQrBitmap(content: String, pxSize: Int): Bitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.MARGIN to 1,
        EncodeHintType.CHARACTER_SET to "UTF-8"
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, pxSize, pxSize, hints)
    val pixels = IntArray(pxSize * pxSize)
    var rowOffset = 0
    for (y in 0 until pxSize) {
        for (x in 0 until pxSize) {
            pixels[rowOffset + x] = if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE
        }
        rowOffset += pxSize
    }
    val bmp = Bitmap.createBitmap(pxSize, pxSize, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, pxSize, 0, 0, pxSize, pxSize)
    bmp
}.getOrNull()
