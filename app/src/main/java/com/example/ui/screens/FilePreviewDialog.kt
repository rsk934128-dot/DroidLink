package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

enum class FilePreviewKind { IMAGE, AUDIO, TEXT, OTHER }

fun detectFilePreviewKind(fileName: String, mimeType: String = ""): FilePreviewKind {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    val mime = mimeType.lowercase()
    return when {
        mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp") -> FilePreviewKind.IMAGE
        mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "ogg", "aac", "3gp", "amr", "flac") -> FilePreviewKind.AUDIO
        mime.startsWith("text/") || ext in setOf("txt", "json", "csv", "log", "md", "xml", "html", "ini", "yaml", "yml", "kt", "js") -> FilePreviewKind.TEXT
        else -> FilePreviewKind.OTHER
    }
}

/**
 * In-app file previewer for Images (with pinch-zoom), Audio (with waveform player & speed),
 * and Text/Documents (monospace scrollable viewer + copy).
 */
@Composable
fun FilePreviewDialog(
    fileName: String,
    mimeType: String,
    localFile: File,
    useBengali: Boolean,
    onDismiss: () -> Unit,
    onOpenExternally: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val kind = remember(fileName, mimeType) { detectFilePreviewKind(fileName, mimeType) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(min = 260.dp, max = 640.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("file_preview_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = if (useBengali) "বন্ধ করুন" else "Close preview"
                        )
                    }
                }

                when (kind) {
                    FilePreviewKind.IMAGE -> ImagePreviewBody(localFile = localFile, fileName = fileName)
                    FilePreviewKind.AUDIO -> AudioPreviewBody(localFile = localFile, fileName = fileName, useBengali = useBengali)
                    FilePreviewKind.TEXT -> TextPreviewBody(localFile = localFile, context = context, useBengali = useBengali)
                    FilePreviewKind.OTHER -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = if (useBengali) "এই ফাইলটি সরাসরি প্রিভিউ করা যায় না" else "No inline preview for this file type",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${localFile.length() / 1024L} KB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (onOpenExternally != null) {
                        Button(
                            onClick = onOpenExternally,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("file_preview_open_ext_btn")
                        ) {
                            Text(if (useBengali) "অন্য অ্যাপে খুলুন" else "Open Externally")
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    TextButton(onClick = onDismiss) {
                        Text(if (useBengali) "বন্ধ করুন" else "Close")
                    }
                }
            }
        }
    }
}

@Composable
private fun ImagePreviewBody(localFile: File, fileName: String) {
    var bitmap by remember(localFile) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(localFile) { mutableStateOf(true) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 4f)
        offset = if (scale > 1.05f) offset + panChange else Offset.Zero
    }

    LaunchedEffect(localFile) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(localFile.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1440 || bounds.outHeight / sample > 1440) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    localFile.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }.getOrNull()
        }
        loading = false
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp, max = 420.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        when {
            loading -> CircularProgressIndicator()
            bitmap != null -> Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = fileName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
                    .transformable(state = transformState)
                    .testTag("file_preview_image")
            )
            else -> Text(
                text = "Could not decode image",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun AudioPreviewBody(localFile: File, fileName: String, useBengali: Boolean) {
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var posMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1.0f) }

    DisposableEffect(localFile) {
        onDispose {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
        }
    }

    LaunchedEffect(isPlaying, mediaPlayer) {
        while (isPlaying && mediaPlayer != null) {
            posMs = runCatching { mediaPlayer?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
            durMs = runCatching { mediaPlayer?.duration?.toLong() ?: durMs }.getOrDefault(durMs)
            delay(200L)
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AudioFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp)
                )
                Text(
                    text = if (isPlaying) {
                        if (useBengali) "বাজানো হচ্ছে..." else "Playing..."
                    } else {
                        if (useBengali) "অডিও প্রিভিউ প্রস্তুত" else "Ready to play"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalIconButton(
                    onClick = {
                        if (isPlaying) {
                            runCatching { mediaPlayer?.pause() }
                            isPlaying = false
                        } else {
                            if (mediaPlayer == null) {
                                val mp = MediaPlayer().apply {
                                    setAudioAttributes(
                                        AudioAttributes.Builder()
                                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                            .setUsage(AudioAttributes.USAGE_MEDIA)
                                            .build()
                                    )
                                    setDataSource(localFile.absolutePath)
                                    prepare()
                                    setOnCompletionListener {
                                        isPlaying = false
                                        posMs = 0L
                                    }
                                }
                                mediaPlayer = mp
                                durMs = runCatching { mp.duration.toLong() }.getOrDefault(0L)
                            }
                            runCatching { mediaPlayer?.start() }
                            isPlaying = true
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("file_preview_audio_toggle")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play"
                    )
                }
            }

            WaveformPlayerBar(
                recordingId = fileName.hashCode().toLong(),
                positionMs = posMs,
                durationMs = durMs,
                playbackSpeed = speed,
                onSeekFraction = { frac ->
                    val mp = mediaPlayer ?: return@WaveformPlayerBar
                    val dur = runCatching { mp.duration }.getOrDefault(0)
                    if (dur > 0) {
                        val target = (dur * frac.coerceIn(0f, 1f)).toInt()
                        runCatching { mp.seekTo(target) }
                        posMs = target.toLong()
                    }
                },
                onChangeSpeed = { next ->
                    speed = next.coerceIn(0.5f, 2.5f)
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        runCatching {
                            mediaPlayer?.playbackParams = mediaPlayer!!.playbackParams.setSpeed(speed)
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun TextPreviewBody(localFile: File, context: Context, useBengali: Boolean) {
    var content by remember(localFile) { mutableStateOf("") }
    var loading by remember(localFile) { mutableStateOf(true) }

    LaunchedEffect(localFile) {
        content = withContext(Dispatchers.IO) {
            runCatching {
                val maxChars = 48_000
                val raw = localFile.readText(Charsets.UTF_8)
                if (raw.length > maxChars) raw.take(maxChars) + "\n\n… (truncated)" else raw
            }.getOrDefault("Unable to read text file.")
        }
        loading = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = 380.dp)
        ) {
            if (loading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                Text(
                    text = content,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                        .testTag("file_preview_text_body")
                )
            }
        }
        FilledTonalButton(
            onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("DroidLink File", content))
                Toast.makeText(
                    context,
                    if (useBengali) "টেক্সট কপি হয়েছে" else "Copied to clipboard",
                    Toast.LENGTH_SHORT
                ).show()
            },
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (useBengali) "টেক্সট কপি" else "Copy Text")
        }
    }
}
