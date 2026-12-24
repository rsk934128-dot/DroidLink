package com.example.service

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.DroidLinkApp

class RemoteMicService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.MIC_START"
        const val ACTION_STOP = "com.example.action.MIC_STOP"
        const val ACTION_TOGGLE_MUTE = "com.example.action.MIC_TOGGLE_MUTE"
        const val ACTION_TOGGLE_SPEAKER = "com.example.action.MIC_TOGGLE_SPEAKER"
        const val EXTRA_FROM_BRIDGE = "extra_from_bridge"

        fun start(context: Context, fromBridge: Boolean = false) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ServiceStateBus.updateMicExchangeState(active = false)
                ServiceStateBus.setLastWebEvent("Microphone permission missing on phone")
                return
            }
            if (!fromBridge && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val eligible = ServiceStateBus.state.value.isAppInForeground ||
                    RemoteControlAccessibilityService.isServiceBound() ||
                    DroidLinkDeviceAdminReceiver.isDeviceOwner(context)
                if (!eligible) {
                    if (WebPortalService.hasMicFgsCapability()) {
                        WebPortalService.startInlineMic(context.applicationContext)
                        return
                    }
                    ServiceStateBus.updateMicExchangeState(active = false)
                    val micBlockedMsg = if (NotificationHelper.canShowInteractiveNotifications(context)) {
                        "Android 14+ blocked background Mic — tap DroidLink notification or enable Accessibility"
                    } else {
                        "Android 14+ blocked background Mic — enable Accessibility on phone for 0-touch silent launch"
                    }
                    RemoteBridgeActivity.onBackgroundBlocked(
                        context = context.applicationContext,
                        action = RemoteBridgeActivity.ACTION_MIC,
                        title = "DroidLink Remote Mic Ready",
                        text = "Tap here to start Remote Mic Exchange on Android 14+",
                        event = micBlockedMsg
                    )
                    return
                }
            }
            val intent = Intent(context, RemoteMicService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_FROM_BRIDGE, fromBridge)
            }
            val started = if (ServiceStateBus.state.value.isAppInForeground) {
                runCatching { context.startService(intent) }
                    .recoverCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                runCatching { ContextCompat.startForegroundService(context, intent) }
            }
            started.onFailure { err ->
                ServiceStateBus.updateMicExchangeState(active = false)
                if (!fromBridge) {
                    RemoteBridgeActivity.onBackgroundBlocked(
                        context = context.applicationContext,
                        action = RemoteBridgeActivity.ACTION_MIC,
                        title = "DroidLink Remote Mic Ready",
                        text = "Tap here to start Remote Mic Exchange on Android 14+",
                        event = "Mic start deferred: ${err.localizedMessage ?: "OS restriction"}"
                    )
                }
            }
        }

        fun stop(context: Context) {
            if (WebPortalService.isInlineMicActive) {
                WebPortalService.stopInlineMic(context)
            }
            val intent = Intent(context, RemoteMicService::class.java).apply { action = ACTION_STOP }
            val sent = runCatching { context.startService(intent) }.isSuccess
            if (!sent) {
                runCatching { context.stopService(intent) }
                ServiceStateBus.updateMicExchangeState(active = false)
            }
        }

        fun toggleMute(context: Context) {
            if (WebPortalService.isInlineMicActive) {
                WebPortalService.toggleInlineMicMute(context)
            } else {
                val intent = Intent(context, RemoteMicService::class.java).apply { action = ACTION_TOGGLE_MUTE }
                runCatching { context.startService(intent) }
            }
        }

        fun toggleSpeaker(context: Context) {
            if (WebPortalService.isInlineMicActive) {
                WebPortalService.toggleInlineMicSpeaker(context)
            } else {
                val intent = Intent(context, RemoteMicService::class.java).apply { action = ACTION_TOGGLE_SPEAKER }
                runCatching { context.startService(intent) }
            }
        }
    }

    private var audioManager: AudioManager? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var micMuted: Boolean = false
    private var speakerOn: Boolean = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopMicExchange()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_MUTE -> {
                micMuted = !micMuted
                (application as? DroidLinkApp)?.webRtcHost?.setMicMuted(micMuted)
                ServiceStateBus.updateMicExchangeState(active = true, muted = micMuted, speakerOn = speakerOn)
                ServiceStateBus.setLastWebEvent(if (micMuted) "Remote Mic muted" else "Remote Mic live")
            }
            ACTION_TOGGLE_SPEAKER -> {
                speakerOn = !speakerOn
                applyAudioRouting(speakerOn)
                ServiceStateBus.updateMicExchangeState(active = true, muted = micMuted, speakerOn = speakerOn)
                ServiceStateBus.setLastWebEvent(if (speakerOn) "Speakerphone ON" else "Speakerphone OFF")
            }
            ACTION_START -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    ServiceStateBus.updateMicExchangeState(active = false)
                    ServiceStateBus.setLastWebEvent("Microphone permission missing on phone")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val fromBridge = intent.getBooleanExtra(EXTRA_FROM_BRIDGE, false)
                if (!startForegroundInternal(fromBridge)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startMicExchange()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundInternal(fromBridge: Boolean): Boolean {
        val stopIntent = Intent(this, RemoteMicService::class.java).apply { action = ACTION_STOP }
        val notification = NotificationHelper.buildSessionNotification(
            context = this,
            title = "DroidLink Remote Mic Exchange",
            text = "Two-way WebRTC microphone & speaker audio active",
            stopIntent = stopIntent,
            requestCode = NotificationHelper.NOTIF_ID_REMOTE_MIC
        )
        val fallbackNotification by lazy {
            NotificationHelper.buildMinimalFallbackNotification(
                context = this,
                title = "DroidLink Remote Mic Exchange",
                text = "Microphone audio active"
            )
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val primaryOk = runCatching {
                    startForeground(
                        NotificationHelper.NOTIF_ID_REMOTE_MIC,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                }.isSuccess
                if (!primaryOk) {
                    startForeground(
                        NotificationHelper.NOTIF_ID_REMOTE_MIC,
                        fallbackNotification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                }
            } else {
                val primaryOk = runCatching {
                    startForeground(NotificationHelper.NOTIF_ID_REMOTE_MIC, notification)
                }.isSuccess
                if (!primaryOk) {
                    startForeground(NotificationHelper.NOTIF_ID_REMOTE_MIC, fallbackNotification)
                }
            }
            true
        } catch (e: Exception) {
            ServiceStateBus.updateMicExchangeState(active = false)
            if (!fromBridge) {
                val micBlockedMsg = if (NotificationHelper.canShowInteractiveNotifications(this)) {
                    "Android 14+ blocked background Mic — tap DroidLink notification or enable Accessibility"
                } else {
                    "Android 14+ blocked background Mic — enable Accessibility on phone for 0-touch silent launch"
                }
                RemoteBridgeActivity.onBackgroundBlocked(
                    context = applicationContext,
                    action = RemoteBridgeActivity.ACTION_MIC,
                    title = "DroidLink Remote Mic Ready",
                    text = "Tap here to start Remote Mic Exchange on Android 14+",
                    event = micBlockedMsg
                )
            } else {
                ServiceStateBus.setLastWebEvent("Mic foreground error: ${e.localizedMessage ?: e.javaClass.simpleName}")
            }
            false
        }
    }

    private fun startMicExchange() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: throw IllegalStateException("AudioManager unavailable")
            audioManager = am
            previousAudioMode = am.mode
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            applyAudioRouting(speakerOn)

            val host = (application as? DroidLinkApp)?.webRtcHost
            host?.ensureInitialized()
            host?.setMicMuted(micMuted)

            ServiceStateBus.updateMicExchangeState(active = true, muted = micMuted, speakerOn = speakerOn)
            ServiceStateBus.setLastWebEvent("Remote Mic Exchange active")
        } catch (e: Exception) {
            ServiceStateBus.updateMicExchangeState(active = false)
            ServiceStateBus.setLastWebEvent("Mic setup error: ${e.localizedMessage ?: e.javaClass.simpleName}")
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
    }

    private fun applyAudioRouting(useSpeaker: Boolean) {
        val am = audioManager ?: (getSystemService(Context.AUDIO_SERVICE) as? AudioManager) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (useSpeaker) {
                val speakerDevice = am.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (speakerDevice != null) {
                    am.setCommunicationDevice(speakerDevice)
                }
            } else {
                am.clearCommunicationDevice()
            }
        } else {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = useSpeaker
        }
    }

    private fun stopMicExchange() {
        (application as? DroidLinkApp)?.webRtcHost?.closeChannel("mic")
        audioManager?.let { am ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { am.clearCommunicationDevice() }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
            }
            runCatching { am.mode = previousAudioMode }
        }
        audioManager = null
        ServiceStateBus.updateMicExchangeState(active = false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        (application as? DroidLinkApp)?.webRtcHost?.closeChannel("mic")
        audioManager?.let { am ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { am.clearCommunicationDevice() }
            }
            runCatching { am.mode = previousAudioMode }
        }
        ServiceStateBus.updateMicExchangeState(active = false)
        super.onDestroy()
    }
}
