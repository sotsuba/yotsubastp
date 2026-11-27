package io.github.sotsuba.yotsubastp.booking

import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** A QR code as a square grid of dark ([isDark]) modules, without the quiet zone (the drawable adds it). */
class QrCode private constructor(val size: Int, private val modules: BooleanArray) {
    fun isDark(x: Int, y: Int): Boolean = modules[y * size + x]

    companion object {
        /** Encodes [text] (UTF-8, error correction M: still scans with ~15% of the code damaged or glared). */
        fun of(text: String): QrCode {
            val matrix = Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix
            val size = matrix.width
            return QrCode(size, BooleanArray(size * size) { matrix.get(it % size, it / size).toInt() == 1 })
        }
    }
}
