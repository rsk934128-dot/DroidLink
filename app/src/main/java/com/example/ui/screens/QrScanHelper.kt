package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

sealed interface ScannedQrAction {
    val rawText: String

    data class DroidLinkPairing(
        override val rawText: String,
        val email: String = "",
        val code: String = "",
        val url: String = ""
    ) : ScannedQrAction

    data class WebLink(
        override val rawText: String,
        val normalizedUrl: String,
        val isHttpOrHttps: Boolean = true
    ) : ScannedQrAction

    data class ExternalUri(
        override val rawText: String,
        val uriString: String,
        val schemeLabel: String
    ) : ScannedQrAction

    data class WifiNetwork(
        override val rawText: String,
        val ssid: String,
        val password: String,
        val securityType: String
    ) : ScannedQrAction

    data class PlainText(
        override val rawText: String
    ) : ScannedQrAction
}

object QrScanClassifier {
    private val httpPrefixRegex = Regex("^https?://.+", RegexOption.IGNORE_CASE)
    private val wwwPrefixRegex = Regex("^www\\.[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+([/:?#].*)?$", RegexOption.IGNORE_CASE)
    private val bareDomainRegex = Regex(
        "^(?!mailto:|tel:|sms:|geo:|wifi:)(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,24}(?::\\d{1,5})?(?:[/?#]\\S*)?$",
        RegexOption.IGNORE_CASE
    )
    private val localIpOrHostRegex = Regex(
        "^(?:localhost|(?:\\d{1,3}\\.){3}\\d{1,3})(?::\\d{1,5})?(?:[/?#]\\S*)?$",
        RegexOption.IGNORE_CASE
    )
    private val explicitUriSchemeRegex = Regex("^([a-zA-Z][a-zA-Z0-9+.-]{1,20}):(.+)$")

    fun classify(rawPayload: String): ScannedQrAction? {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return null

        // 1. DroidLink pairing deep link: droidlink://pair?... or droidlink://?... with pairing params
        if (trimmed.startsWith("droidlink://", ignoreCase = true)) {
            val uri = runCatching { Uri.parse(trimmed) }.getOrNull()
            val email = uri?.getQueryParameter("email").orEmpty().trim().lowercase(Locale.ROOT)
            val code = uri?.getQueryParameter("code")
                ?: uri?.getQueryParameter("pin")
                ?: ""
            val cleanCode = code.trim()
            val rawUrl = uri?.getQueryParameter("url").orEmpty().trim()
            val ip = uri?.getQueryParameter("ip").orEmpty().trim()
            val port = uri?.getQueryParameter("port").orEmpty().trim().ifBlank { "8080" }
            val resolvedUrl = rawUrl.ifBlank {
                if (ip.isNotBlank() && ip != "0.0.0.0") "http://$ip:$port" else ""
            }
            val host = uri?.host.orEmpty().lowercase(Locale.ROOT)
            if (host == "pair" || email.isNotEmpty() || cleanCode.isNotEmpty() || resolvedUrl.isNotEmpty()) {
                return ScannedQrAction.DroidLinkPairing(
                    rawText = trimmed,
                    email = email,
                    code = cleanCode,
                    url = resolvedUrl
                )
            }
            return ScannedQrAction.ExternalUri(
                rawText = trimmed,
                uriString = trimmed,
                schemeLabel = "DROIDLINK"
            )
        }

        // 2. JSON payload for DroidLink pairing
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            val json = runCatching { JSONObject(trimmed) }.getOrNull()
            if (json != null) {
                val email = json.optString("email", "").trim().lowercase(Locale.ROOT)
                val code = json.optString("code", json.optString("pin", "")).trim()
                val ip = json.optString("ip", "").trim()
                val port = json.optInt("port", 8080).coerceIn(1, 65535)
                val url = json.optString("url", json.optString("vercelUrl", "")).trim()
                    .ifBlank { if (ip.isNotBlank() && ip != "0.0.0.0") "http://$ip:$port" else "" }
                if (email.isNotEmpty() || code.isNotEmpty() || url.isNotEmpty()) {
                    return ScannedQrAction.DroidLinkPairing(
                        rawText = trimmed,
                        email = email,
                        code = code,
                        url = url
                    )
                }
            }
        }

        // 3. Wi-Fi QR code (WIFI:T:WPA;S:MyWifi;P:secret;;)
        if (trimmed.startsWith("WIFI:", ignoreCase = true)) {
            val wifi = parseWifiQr(trimmed)
            if (wifi != null) return wifi
        }

        // 4. Standard HTTP/HTTPS URL (no newlines or spaces inside URL)
        val firstLine = trimmed.lineSequence().firstOrNull()?.trim().orEmpty()
        if (!firstLine.contains(' ') && httpPrefixRegex.matches(firstLine)) {
            val normalized = normalizeHttpScheme(firstLine)
            return ScannedQrAction.WebLink(
                rawText = trimmed,
                normalizedUrl = normalized,
                isHttpOrHttps = true
            )
        }

        // 5. Domain starting with www.
        if (!firstLine.contains(' ') && wwwPrefixRegex.matches(firstLine)) {
            return ScannedQrAction.WebLink(
                rawText = trimmed,
                normalizedUrl = "https://$firstLine",
                isHttpOrHttps = true
            )
        }

        // 6. Local IP / localhost link without scheme (e.g. 192.168.1.5:8080)
        if (!firstLine.contains(' ') && localIpOrHostRegex.matches(firstLine)) {
            return ScannedQrAction.WebLink(
                rawText = trimmed,
                normalizedUrl = "http://$firstLine",
                isHttpOrHttps = true
            )
        }

        // 7. Bare domain link without scheme (e.g. google.com, youtube.com/watch?v=...)
        if (!firstLine.contains(' ') && bareDomainRegex.matches(firstLine)) {
            return ScannedQrAction.WebLink(
                rawText = trimmed,
                normalizedUrl = "https://$firstLine",
                isHttpOrHttps = true
            )
        }

        // 8. Actionable URI schemes (tel:, mailto:, sms:, geo:, upi://, tg://, whatsapp://, etc.)
        val schemeMatch = explicitUriSchemeRegex.matchEntire(firstLine)
        if (schemeMatch != null && !firstLine.contains(' ')) {
            val scheme = schemeMatch.groupValues[1].lowercase(Locale.ROOT)
            val body = schemeMatch.groupValues[2]
            if (body.isNotBlank() && isSupportedExternalScheme(scheme)) {
                return ScannedQrAction.ExternalUri(
                    rawText = trimmed,
                    uriString = firstLine,
                    schemeLabel = scheme.uppercase(Locale.ROOT)
                )
            }
        }

        // 9. Fallback: arbitrary plain text / barcode value
        return ScannedQrAction.PlainText(rawText = trimmed)
    }

    fun buildGoogleSearchUrl(query: String): String {
        val encoded = runCatching { URLEncoder.encode(query.trim(), "UTF-8") }.getOrDefault(query.trim())
        return "https://www.google.com/search?q=$encoded"
    }

    private fun normalizeHttpScheme(url: String): String {
        return when {
            url.startsWith("HTTPS://", ignoreCase = true) -> "https://" + url.substring(8)
            url.startsWith("HTTP://", ignoreCase = true) -> "http://" + url.substring(7)
            else -> url
        }
    }

    private fun isSupportedExternalScheme(scheme: String): Boolean {
        return scheme in setOf(
            "tel", "mailto", "sms", "smsto", "mmsto", "geo",
            "upi", "tg", "whatsapp", "fb", "instagram", "youtube",
            "market", "intent", "bitcoin", "ethereum"
        ) || scheme.length >= 2
    }

    private fun parseWifiQr(raw: String): ScannedQrAction.WifiNetwork? {
        val payload = raw.substringAfter("WIFI:", "").trim()
        if (payload.isEmpty()) return null
        val fields = mutableMapOf<String, String>()
        val token = StringBuilder()
        var currentKey: String? = null
        var escaping = false

        for (ch in payload) {
            if (escaping) {
                token.append(ch)
                escaping = false
                continue
            }
            if (ch == '\\') {
                escaping = true
                continue
            }
            if (ch == ':' && currentKey == null) {
                currentKey = token.toString().uppercase(Locale.ROOT)
                token.clear()
            } else if (ch == ';') {
                if (currentKey != null) {
                    fields[currentKey] = token.toString()
                    currentKey = null
                }
                token.clear()
            } else {
                token.append(ch)
            }
        }
        val ssid = fields["S"].orEmpty()
        if (ssid.isBlank()) return null
        return ScannedQrAction.WifiNetwork(
            rawText = raw,
            ssid = ssid,
            password = fields["P"].orEmpty(),
            securityType = fields["T"].orEmpty().ifBlank { "WPA" }
        )
    }
}

fun openScannedUriInBrowser(context: Context, uriString: String): Boolean {
    return try {
        val parsed = Uri.parse(uriString)
        val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        // Retry without CATEGORY_BROWSABLE in case a non-browser app handles tel:/upi:/mailto:
        runCatching {
            val fallbackIntent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallbackIntent)
        }.isSuccess
    } catch (_: Throwable) {
        false
    }
}

private val zxingHints = mapOf(
    DecodeHintType.TRY_HARDER to true,
    DecodeHintType.POSSIBLE_FORMATS to listOf(
        BarcodeFormat.QR_CODE,
        BarcodeFormat.AZTEC,
        BarcodeFormat.DATA_MATRIX,
        BarcodeFormat.PDF_417,
        BarcodeFormat.EAN_13,
        BarcodeFormat.CODE_128
    )
)

fun decodeQrWithZxingFromYuv(imageProxy: ImageProxy): String? {
    return runCatching {
        val yPlane = imageProxy.planes.firstOrNull() ?: return null
        val buffer = yPlane.buffer
        val data = ByteArray(buffer.remaining())
        buffer.get(data)
        val rowStride = yPlane.rowStride
        val width = imageProxy.width
        val height = imageProxy.height
        val yBytes = if (rowStride == width) {
            data
        } else {
            ByteArray(width * height).also { out ->
                for (row in 0 until height) {
                    val srcOffset = row * rowStride
                    if (srcOffset + width <= data.size) {
                        System.arraycopy(data, srcOffset, out, row * width, width)
                    }
                }
            }
        }
        val source = PlanarYUVLuminanceSource(yBytes, width, height, 0, 0, width, height, false)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val reader = MultiFormatReader().apply { setHints(zxingHints) }
        reader.decodeWithState(bitmap)?.text?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()
}

fun decodeQrWithZxingFromUri(context: Context, uri: Uri): String? {
    return runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        val maxDim = maxOf(opts.outWidth, opts.outHeight)
        while (maxDim / sample > 1400) {
            sample *= 2
        }
        val loadOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, loadOpts)
        } ?: return null
        try {
            val w = bmp.width
            val h = bmp.height
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = RGBLuminanceSource(w, h, pixels)
            val binary = BinaryBitmap(HybridBinarizer(source))
            val reader = MultiFormatReader().apply { setHints(zxingHints) }
            reader.decodeWithState(binary)?.text?.trim()?.takeIf { it.isNotEmpty() }
        } finally {
            bmp.recycle()
        }
    }.getOrNull()
}
