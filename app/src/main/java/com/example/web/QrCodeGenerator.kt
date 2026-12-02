package com.example.web

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

object QrCodeGenerator {

    fun toBitmap(content: String, sizePx: Int = 512): Bitmap? {
        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 1)
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            for (x in 0 until sizePx) {
                for (y in 0 until sizePx) {
                    bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                }
            }
            bmp
        }.getOrNull()
    }

    fun toSvg(content: String, sizePx: Int = 240): String {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
        val width = matrix.width
        val height = matrix.height
        val sb = StringBuilder()
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $width $height\" width=\"$sizePx\" height=\"$sizePx\">")
        sb.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>")
        sb.append("<path fill=\"#0b101b\" d=\"")
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (matrix[x, y]) {
                    sb.append("M").append(x).append(",").append(y).append("h1v1h-1z")
                }
            }
        }
        sb.append("\"/></svg>")
        return sb.toString()
    }
}
