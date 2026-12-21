package com.mugiverse.community.qr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** QR content for a friend code. Only MugiVerse understands it; it isn't a link. */
fun friendQrContent(code: String): String = "MUGIFRIEND:$code"

/** Reads a scanned QR (or pasted text) back into a friend code; null if it isn't one. */
fun friendCodeFrom(scanned: String?): String? {
    val raw = scanned?.trim()?.uppercase() ?: return null
    val body = raw.removePrefix("MUGIFRIEND:").replace(Regex("[^A-Z0-9]"), "")
    return if (body.length == 10 || body.length == 15) body.chunked(5).joinToString("-") else null
}

/** A square QR module grid (true = dark), made on the device; null if it can't be encoded. */
/** TV copy: QR modules from ZXing (was expect/actual on the phone). */
fun qrModules(text: String): List<BooleanArray>? = runCatching {
    val hints = mapOf(com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M, com.google.zxing.EncodeHintType.MARGIN to 0)
    val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, hints)
    (0 until matrix.height).map { y -> BooleanArray(matrix.width) { x -> matrix.get(x, y) } }
}.getOrNull()

/**
 * Opens the scanner. The camera permission is requested by the scanner only at this moment;
 * returns a launcher to call from a button. [onResult] gets the scanned text or null.
 */
@Composable
/** TV copy: TVs have no camera to scan with; codes are typed instead. */
fun rememberQrScanner(onResult: (String?) -> Unit): () -> Unit = { onResult(null) }

/** A plain QR for any text (the MugiVerse website link on the invite card). */
@Composable
fun TextQrCode(text: String, size: Dp = 200.dp) {
    val modules = remember(text) { qrModules(text) } ?: return
    Canvas(Modifier.size(size).semantics { contentDescription = "QR code for the MugiVerse website" }) {
        drawRect(Color.White)
        val n = modules.size
        val quiet = 2
        val cell = this.size.minDimension / (n + quiet * 2)
        for (y in 0 until n) for (x in 0 until n) if (modules[y][x]) {
            drawRect(Color.Black, topLeft = androidx.compose.ui.geometry.Offset((x + quiet) * cell, (y + quiet) * cell), size = androidx.compose.ui.geometry.Size(cell, cell))
        }
    }
}

@Composable
fun FriendQrCode(code: String, size: Dp = 200.dp) {
    val modules = remember(code) { qrModules(friendQrContent(code)) } ?: return
    Canvas(Modifier.size(size).semantics { contentDescription = "QR code for your friend code" }) {
        drawRect(Color.White)
        val quiet = 2
        val n = modules.size + quiet * 2
        val cell = this.size.minDimension / n
        modules.forEachIndexed { y, row ->
            row.forEachIndexed { x, dark ->
                if (dark) drawRect(Color.Black, Offset((x + quiet) * cell, (y + quiet) * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}
