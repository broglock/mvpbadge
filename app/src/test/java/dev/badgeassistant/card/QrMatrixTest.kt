package dev.badgeassistant.card

import com.google.zxing.BinaryBitmap
import com.google.zxing.LuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Test

class QrMatrixTest {
    /** Renders the matrix 4 px per module, black on white, for ZXing's own reader. */
    private class MatrixSource(private val m: BitMatrix, private val scale: Int = 4) : LuminanceSource(m.width * scale, m.height * scale) {
        override fun getRow(y: Int, row: ByteArray?): ByteArray {
            val r = row?.takeIf { it.size >= width } ?: ByteArray(width)
            for (x in 0 until width) r[x] = if (m.get(x / scale, y / scale)) 0 else 255.toByte()
            return r
        }
        override fun getMatrix(): ByteArray = ByteArray(width * height).also { a -> for (y in 0 until height) getRow(y, null).copyInto(a, y * width) }
    }

    private fun decode(text: String) = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(MatrixSource(QrMatrix.encode(text))))).text

    @Test fun qrRoundTrips() {
        val url = "https://www.linkedin.com/in/jdoe"
        assertEquals(url, decode(url))
        val v = CardContent.vcard(Card("Jo Doe", "Security Architect", "Contoso", "jo@contoso.com", url))!!
        assertEquals(v, decode(v))
    }
}
