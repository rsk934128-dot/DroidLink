package com.example.service

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream

internal object CameraFrameConverter {

    fun yuv420ToNv21(image: ImageProxy): ByteArray {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuffer = yPlane.buffer.duplicate().apply { rewind() }
        val uBuffer = uPlane.buffer.duplicate().apply { rewind() }
        val vBuffer = vPlane.buffer.duplicate().apply { rewind() }

        val ySize = width * height
        val chromaHeight = (height + 1) / 2
        val chromaWidth = (width + 1) / 2
        val nv21 = ByteArray(ySize + chromaWidth * chromaHeight * 2)

        val yRowStride = yPlane.rowStride.coerceAtLeast(width)
        val yPixelStride = yPlane.pixelStride.coerceAtLeast(1)
        if (yRowStride == width && yPixelStride == 1 && yBuffer.remaining() >= ySize) {
            yBuffer.get(nv21, 0, ySize)
        } else {
            var pos = 0
            val rowBuf = ByteArray(yRowStride)
            for (row in 0 until height) {
                val toRead = minOf(yRowStride, yBuffer.remaining())
                if (toRead > 0) {
                    yBuffer.get(rowBuf, 0, toRead)
                }
                if (yPixelStride == 1) {
                    val copyLen = minOf(width, toRead)
                    if (copyLen > 0) {
                        System.arraycopy(rowBuf, 0, nv21, pos, copyLen)
                    }
                    pos += width
                } else {
                    for (col in 0 until width) {
                        val idx = col * yPixelStride
                        nv21[pos++] = if (idx < toRead) rowBuf[idx] else 0
                    }
                }
            }
        }

        val vRowStride = vPlane.rowStride.coerceAtLeast(chromaWidth)
        val uRowStride = uPlane.rowStride.coerceAtLeast(chromaWidth)
        val vPixelStride = vPlane.pixelStride.coerceAtLeast(1)
        val uPixelStride = uPlane.pixelStride.coerceAtLeast(1)

        var uvPos = ySize
        val vRow = ByteArray(vRowStride)
        val uRow = ByteArray(uRowStride)
        for (row in 0 until chromaHeight) {
            val vRead = minOf(vRowStride, vBuffer.remaining())
            val uRead = minOf(uRowStride, uBuffer.remaining())
            if (vRead > 0) vBuffer.get(vRow, 0, vRead)
            if (uRead > 0) uBuffer.get(uRow, 0, uRead)
            for (col in 0 until chromaWidth) {
                if (uvPos + 1 >= nv21.size) break
                val vIdx = col * vPixelStride
                val uIdx = col * uPixelStride
                nv21[uvPos++] = if (vIdx < vRead) vRow[vIdx] else 128.toByte()
                nv21[uvPos++] = if (uIdx < uRead) uRow[uIdx] else 128.toByte()
            }
        }
        return nv21
    }

    fun nv21ToJpeg(nv21: ByteArray, width: Int, height: Int, rotation: Int, quality: Int = 72): ByteArray? {
        if (width <= 0 || height <= 0 || nv21.isEmpty()) return null
        return runCatching {
            val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            val rawOut = ByteArrayOutputStream()
            val compressed = yuvImage.compressToJpeg(Rect(0, 0, width, height), quality, rawOut)
            if (!compressed) return@runCatching null
            val rawBytes = rawOut.toByteArray()
            if (rawBytes.isEmpty()) return@runCatching null
            if (rotation == 0) {
                rawBytes
            } else {
                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                    ?: return@runCatching rawBytes
                rotateAndEncodeJpeg(bmp, rotation, quality)
            }
        }.getOrNull()
    }

    fun imageProxyToJpegFallback(image: ImageProxy, rotation: Int, quality: Int = 72): ByteArray? {
        return runCatching {
            if (image.format == ImageFormat.JPEG && image.planes.isNotEmpty()) {
                val buf = image.planes[0].buffer.duplicate().apply { rewind() }
                val raw = ByteArray(buf.remaining())
                buf.get(raw)
                if (raw.isEmpty()) return@runCatching null
                if (rotation == 0) return@runCatching raw
                val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return@runCatching raw
                return@runCatching rotateAndEncodeJpeg(bmp, rotation, quality)
            }
            val bmp = image.toBitmap()
            rotateAndEncodeJpeg(bmp, rotation, quality)
        }.getOrNull()
    }

    private fun rotateAndEncodeJpeg(bmp: Bitmap, rotation: Int, quality: Int): ByteArray? {
        var rotated: Bitmap? = null
        return try {
            val outBmp = if (rotation != 0) {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true).also {
                    rotated = it
                }
            } else {
                bmp
            }
            val out = ByteArrayOutputStream()
            val ok = outBmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (ok && out.size() > 0) out.toByteArray() else null
        } finally {
            if (rotated != null && rotated !== bmp) {
                rotated?.recycle()
            }
            bmp.recycle()
        }
    }
}
