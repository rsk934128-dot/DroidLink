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

    private class Scratch {
        var rowBuf = ByteArray(0)
        var vRow = ByteArray(0)
        var uRow = ByteArray(0)
        val outStream = ByteArrayOutputStream(32 * 1024)

        fun ensureRow(size: Int): ByteArray {
            if (rowBuf.size < size) rowBuf = ByteArray(size)
            return rowBuf
        }

        fun ensureVRow(size: Int): ByteArray {
            if (vRow.size < size) vRow = ByteArray(size)
            return vRow
        }

        fun ensureURow(size: Int): ByteArray {
            if (uRow.size < size) uRow = ByteArray(size)
            return uRow
        }
    }

    private val scratchLocal = object : ThreadLocal<Scratch>() {
        override fun initialValue(): Scratch = Scratch()
    }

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
        val scratch = scratchLocal.get() ?: Scratch()

        val yRowStride = yPlane.rowStride.coerceAtLeast(width)
        val yPixelStride = yPlane.pixelStride.coerceAtLeast(1)
        if (yRowStride == width && yPixelStride == 1 && yBuffer.remaining() >= ySize) {
            yBuffer.get(nv21, 0, ySize)
        } else {
            var pos = 0
            val rowBuf = scratch.ensureRow(yRowStride)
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

        // Fast path: tightly packed semi-planar NV21 where V and U are already interleaved (V, U, V, U...)
        val expectedUvBytes = chromaWidth * chromaHeight * 2
        if (vPixelStride == 2 && uPixelStride == 2 &&
            vRowStride == width && uRowStride == width &&
            vBuffer.remaining() >= expectedUvBytes - 1 &&
            uBuffer.remaining() >= expectedUvBytes - 1 &&
            vBuffer.get(1) == uBuffer.get(0)
        ) {
            val copyLen = minOf(expectedUvBytes, vBuffer.remaining())
            vBuffer.get(nv21, ySize, copyLen)
            if (copyLen < expectedUvBytes && uBuffer.remaining() >= expectedUvBytes - 1) {
                nv21[ySize + expectedUvBytes - 1] = uBuffer.get(expectedUvBytes - 2)
            }
            return nv21
        }

        var uvPos = ySize
        val vRow = scratch.ensureVRow(vRowStride)
        val uRow = scratch.ensureURow(uRowStride)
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

    /**
     * Direct NV21 byte rotation for even-dimension frames (avoids JPEG->Bitmap->rotate->JPEG double encode).
     */
    private fun rotateNv21Even(
        src: ByteArray,
        width: Int,
        height: Int,
        normalizedRotation: Int
    ): Triple<ByteArray, Int, Int>? {
        if (width <= 0 || height <= 0 || (width and 1) != 0 || (height and 1) != 0) return null
        val ySize = width * height
        val expectedSize = ySize + ySize / 2
        if (src.size < expectedSize) return null
        val halfW = width shr 1
        val halfH = height shr 1

        return when (normalizedRotation) {
            90 -> {
                val dst = ByteArray(expectedSize)
                var yPos = 0
                for (x in 0 until width) {
                    var idx = (height - 1) * width + x
                    for (y in height - 1 downTo 0) {
                        dst[yPos++] = src[idx]
                        idx -= width
                    }
                }
                var uvPos = ySize
                val uvRowStride = halfW shl 1
                for (cx in 0 until halfW) {
                    var srcIdx = ySize + (halfH - 1) * uvRowStride + (cx shl 1)
                    for (cy in halfH - 1 downTo 0) {
                        dst[uvPos++] = src[srcIdx]
                        dst[uvPos++] = src[srcIdx + 1]
                        srcIdx -= uvRowStride
                    }
                }
                Triple(dst, height, width)
            }
            180 -> {
                val dst = ByteArray(expectedSize)
                var yPos = 0
                for (i in ySize - 1 downTo 0) {
                    dst[yPos++] = src[i]
                }
                var uvPos = ySize
                val totalPairs = halfW * halfH
                for (p in totalPairs - 1 downTo 0) {
                    val srcIdx = ySize + (p shl 1)
                    dst[uvPos++] = src[srcIdx]
                    dst[uvPos++] = src[srcIdx + 1]
                }
                Triple(dst, width, height)
            }
            270 -> {
                val dst = ByteArray(expectedSize)
                var yPos = 0
                for (x in width - 1 downTo 0) {
                    var idx = x
                    for (y in 0 until height) {
                        dst[yPos++] = src[idx]
                        idx += width
                    }
                }
                var uvPos = ySize
                val uvRowStride = halfW shl 1
                for (cx in halfW - 1 downTo 0) {
                    var srcIdx = ySize + (cx shl 1)
                    for (cy in 0 until halfH) {
                        dst[uvPos++] = src[srcIdx]
                        dst[uvPos++] = src[srcIdx + 1]
                        srcIdx += uvRowStride
                    }
                }
                Triple(dst, height, width)
            }
            else -> Triple(src, width, height)
        }
    }

    fun nv21ToJpeg(nv21: ByteArray, width: Int, height: Int, rotation: Int, quality: Int = 68): ByteArray? {
        if (width <= 0 || height <= 0 || nv21.isEmpty()) return null
        val normRot = ((rotation % 360) + 360) % 360
        return runCatching {
            val out = (scratchLocal.get() ?: Scratch()).outStream
            val directRotated = if (normRot == 90 || normRot == 180 || normRot == 270) {
                rotateNv21Even(nv21, width, height, normRot)
            } else {
                null
            }
            if (directRotated != null) {
                val (rotBytes, rotW, rotH) = directRotated
                out.reset()
                val yuvImage = YuvImage(rotBytes, ImageFormat.NV21, rotW, rotH, null)
                val compressed = yuvImage.compressToJpeg(Rect(0, 0, rotW, rotH), quality, out)
                if (!compressed || out.size() == 0) return@runCatching null
                return@runCatching out.toByteArray()
            }

            out.reset()
            val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            val compressed = yuvImage.compressToJpeg(Rect(0, 0, width, height), quality, out)
            if (!compressed || out.size() == 0) return@runCatching null
            val rawBytes = out.toByteArray()
            if (normRot == 0) {
                rawBytes
            } else {
                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                    ?: return@runCatching rawBytes
                rotateAndEncodeJpeg(bmp, normRot, quality)
            }
        }.getOrNull()
    }

    fun imageProxyToJpegFallback(image: ImageProxy, rotation: Int, quality: Int = 68): ByteArray? {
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
            val out = (scratchLocal.get() ?: Scratch()).outStream
            out.reset()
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
