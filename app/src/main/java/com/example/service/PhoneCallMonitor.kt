package com.example.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import android.util.Log
import com.example.data.model.CallMode
import com.example.data.repository.DroidLinkRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PhoneCallMonitor(
    private val context: Context,
    private val repository: DroidLinkRepository
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, err ->
            Log.w("PhoneCallMonitor", "Unhandled call monitor error", err)
        }
    )
    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    private var telephonyCallback: Any? = null
    @Suppress("DEPRECATION")
    private var legacyListener: PhoneStateListener? = null
    private var isMonitoring = false
    private var activeCallStartedByMonitor = false

    fun startMonitoring() {
        if (isMonitoring) return
        val tm = telephonyManager ?: return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { startMonitoring() }
            return
        }

        val registered = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleCallState(state, "")
                    }
                }
                telephonyCallback = callback
                tm.registerTelephonyCallback(context.mainExecutor, callback)
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleCallState(state, phoneNumber.orEmpty())
                    }
                }
                legacyListener = listener
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
        }.isSuccess
        isMonitoring = registered
    }

    fun stopMonitoring() {
        if (!isMonitoring) return
        val tm = telephonyManager
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (telephonyCallback as? TelephonyCallback)?.let {
                    tm?.unregisterTelephonyCallback(it)
                }
                telephonyCallback = null
            } else {
                @Suppress("DEPRECATION")
                legacyListener?.let {
                    tm?.listen(it, PhoneStateListener.LISTEN_NONE)
                }
                legacyListener = null
            }
        }
        isMonitoring = false
    }

    private fun handleCallState(state: Int, phoneNumber: String) {
        scope.launch {
            runCatching {
                val settings = repository.getSettings()
                if (!settings.autoRecordPhoneCalls) return@launch
                val hasAudioPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED

                when (state) {
                    TelephonyManager.CALL_STATE_OFFHOOK -> {
                        if (hasAudioPerm && !ServiceStateBus.state.value.isCallRecording) {
                            activeCallStartedByMonitor = true
                            RemoteBridgeActivity.launchViaBridgeOrDirect(
                                context = context,
                                action = RemoteBridgeActivity.ACTION_RECORDING,
                                callMode = CallMode.OFFLINE_GSM.name,
                                phoneNumber = phoneNumber
                            )
                        }
                    }
                    TelephonyManager.CALL_STATE_IDLE -> {
                        if (activeCallStartedByMonitor && ServiceStateBus.state.value.isCallRecording) {
                            activeCallStartedByMonitor = false
                            CallRecorderService.stop(context)
                        }
                    }
                }
            }
        }
    }
}
