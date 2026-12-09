package com.example.service

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import android.util.Log
import com.example.DroidLinkApp
import com.example.data.prefs.AppSettings
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object SimChangeMonitor {
    private const val ACTION_SIM_STATE_CHANGED = "android.intent.action.SIM_STATE_CHANGED"
    private const val ALERT_COOLDOWN_MS = 45_000L

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("SimChangeMonitor", "Unhandled SIM monitor error", err)
        }
    )
    private val evalMutex = Mutex()

    @Volatile
    private var debounceJob: Job? = null

    @Volatile
    private var lastAlertSignature: String? = null

    @Volatile
    private var lastAlertSentAt: Long = 0L

    @Volatile
    private var simReceiver: BroadcastReceiver? = null

    @Volatile
    private var subscriptionsListener: SubscriptionManager.OnSubscriptionsChangedListener? = null

    @Volatile
    var onUrgentSync: (() -> Unit)? = null

    fun buildSignatureAndSummary(sims: List<SimCardInfo>): Pair<String, String> {
        if (sims.isEmpty()) {
            return "NO_SIM" to "No active SIM"
        }
        val sorted = sims.sortedWith(compareBy({ it.slotIndex }, { it.subscriptionId }))
        val signature = sorted.joinToString("|") { s ->
            val carrier = s.carrierName.trim().lowercase().ifBlank { "sim" }
            val num = s.phoneNumber.trim()
            val iso = s.countryIso.trim().lowercase()
            "S${s.slotIndex}:$carrier:${s.mcc}-${s.mnc}:$iso:$num"
        }
        val summary = sorted.joinToString(" | ") { s ->
            val parts = mutableListOf<String>()
            parts.add("SIM${s.slotIndex}: ${s.carrierName.ifBlank { "Carrier" }}")
            if (s.phoneNumber.isNotBlank()) parts.add("(${s.phoneNumber})")
            if (s.mcc.isNotBlank() || s.mnc.isNotBlank()) parts.add("[${s.mcc}-${s.mnc}]")
            parts.joinToString(" ")
        }
        return signature to summary
    }

    fun syncBusFromSettings(
        context: Context,
        settings: AppSettings,
        sims: List<SimCardInfo>? = null
    ) {
        val currentList = sims ?: ServiceStateBus.state.value.simCards
        val (_, currentSummary) = buildSignatureAndSummary(currentList)
        ServiceStateBus.updateSimWatchState(
            enabled = settings.simWatchEnabled,
            trustedSummary = settings.trustedSimSummary,
            currentSummary = currentSummary
        )
    }

    fun evaluateAsync(context: Context, rawSims: List<SimCardInfo>? = null) {
        val appCtx = context.applicationContext
        scope.launch {
            runCatching { evaluate(appCtx, rawSims) }
        }
    }

    suspend fun evaluate(context: Context, rawSims: List<SimCardInfo>? = null) {
        val app = context.applicationContext as? DroidLinkApp ?: return
        evalMutex.withLock {
            val settings = app.repository.getSettings()
            val sims = rawSims ?: DeviceTelemetryHelper.readSimCards(app)
            val (signature, summary) = buildSignatureAndSummary(sims)

            if (settings.trustedSimSignature.isBlank()) {
                if (sims.isNotEmpty()) {
                    app.repository.setTrustedSimBaseline(signature, summary)
                    ServiceStateBus.updateSimWatchState(
                        enabled = settings.simWatchEnabled,
                        trustedSummary = summary,
                        currentSummary = summary
                    )
                } else {
                    ServiceStateBus.updateSimWatchState(
                        enabled = settings.simWatchEnabled,
                        trustedSummary = "",
                        currentSummary = summary
                    )
                }
                lastAlertSignature = null
                return@withLock
            }

            ServiceStateBus.updateSimWatchState(
                enabled = settings.simWatchEnabled,
                trustedSummary = settings.trustedSimSummary,
                currentSummary = summary
            )

            if (!settings.simWatchEnabled) {
                lastAlertSignature = null
                return@withLock
            }

            if (signature != settings.trustedSimSignature) {
                val now = System.currentTimeMillis()
                val shouldNotify = (lastAlertSignature != signature) ||
                    (now - lastAlertSentAt >= ALERT_COOLDOWN_MS)
                if (shouldNotify) {
                    lastAlertSignature = signature
                    lastAlertSentAt = now
                    val trustedLabel = settings.trustedSimSummary.ifBlank { "Trusted SIM" }
                    val msg = if (signature == "NO_SIM") {
                        if (settings.useBengaliUi) {
                            "সিম কার্ড অ্যালার্ট: ডিভাইসের সিম কার্ড খুলে ফেলা হয়েছে! (আগের সিম: $trustedLabel)"
                        } else {
                            "SIM ALERT: Active SIM removed from device! (Previous: $trustedLabel)"
                        }
                    } else {
                        if (settings.useBengaliUi) {
                            "সিম পরিবর্তন অ্যালার্ট: নতুন সিম পাওয়া গেছে → $summary (আগের: $trustedLabel)"
                        } else {
                            "SIM CHANGE ALERT: New SIM detected → $summary (Trusted: $trustedLabel)"
                        }
                    }
                    ServiceStateBus.recordSimChangeAlert(
                        message = msg,
                        alertTimeMs = now,
                        currentSummary = summary
                    )
                    ServiceStateBus.addAdminAudit(msg)
                    ServiceStateBus.setLastWebEvent("SIM Change Alert: $summary")
                    NotificationHelper.showSimAlertNotification(
                        context = app,
                        title = if (settings.useBengaliUi) "সিম কার্ড পরিবর্তন অ্যালার্ট!" else "SIM Card Change Alert!",
                        text = msg
                    )
                    onUrgentSync?.invoke()
                }
            } else {
                lastAlertSignature = null
            }
        }
    }

    suspend fun trustCurrentSims(context: Context): String {
        val app = context.applicationContext as? DroidLinkApp ?: return "No active SIM"
        return evalMutex.withLock {
            val settings = app.repository.getSettings()
            val sims = DeviceTelemetryHelper.readSimCards(app)
            val (signature, summary) = buildSignatureAndSummary(sims)
            if (sims.isNotEmpty()) {
                app.repository.setTrustedSimBaseline(signature, summary)
            } else {
                app.repository.setTrustedSimBaseline("", "")
            }
            lastAlertSignature = null
            lastAlertSentAt = 0L
            val trustedText = if (sims.isNotEmpty()) summary else ""
            ServiceStateBus.clearSimChangeAlerts(newTrustedSummary = trustedText)
            ServiceStateBus.updateSimWatchState(
                enabled = settings.simWatchEnabled,
                trustedSummary = trustedText,
                currentSummary = summary
            )
            NotificationHelper.cancelSimAlertNotification(app)
            val auditMsg = if (settings.useBengaliUi) {
                "বর্তমান সিম ট্রাস্ট করা হয়েছে: $summary"
            } else {
                "Trusted SIM baseline updated: $summary"
            }
            ServiceStateBus.addAdminAudit(auditMsg)
            ServiceStateBus.setLastWebEvent("SIM Baseline Updated")
            onUrgentSync?.invoke()
            summary
        }
    }

    fun clearAlerts(context: Context) {
        val appCtx = context.applicationContext
        lastAlertSignature = null
        lastAlertSentAt = 0L
        ServiceStateBus.clearSimChangeAlerts()
        NotificationHelper.cancelSimAlertNotification(appCtx)
        ServiceStateBus.addAdminAudit("SIM alerts cleared")
        onUrgentSync?.invoke()
    }

    private fun scheduleDebouncedEvaluate(context: Context) {
        val appCtx = context.applicationContext
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(1200L)
            val sims = DeviceTelemetryHelper.readSimCards(appCtx)
            val current = ServiceStateBus.state.value
            ServiceStateBus.updateSimAndLocation(
                localIp = DeviceTelemetryHelper.getLocalIpAddress(),
                simCards = sims,
                gpsLat = current.gpsLat,
                gpsLon = current.gpsLon,
                gpsAccuracyMeters = current.gpsAccuracyMeters,
                gpsProvider = current.gpsProvider,
                gpsUpdatedAt = current.gpsUpdatedAt
            )
            runCatching { evaluate(appCtx, sims) }
        }
    }

    @SuppressLint("MissingPermission")
    fun registerSystemCallbacks(context: Context) {
        val appCtx = context.applicationContext
        if (simReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action != ACTION_SIM_STATE_CHANGED) return
                    val stateExtra = intent.getStringExtra("ss").orEmpty()
                    if (stateExtra == "NOT_READY" || stateExtra == "UNKNOWN") return
                    scheduleDebouncedEvaluate(appCtx)
                }
            }
            simReceiver = receiver
            runCatching {
                ContextCompat.registerReceiver(
                    appCtx,
                    receiver,
                    IntentFilter(ACTION_SIM_STATE_CHANGED),
                    ContextCompat.RECEIVER_EXPORTED
                )
            }
        }

        if (subscriptionsListener == null && DeviceTelemetryHelper.hasPhoneStatePermission(appCtx)) {
            Handler(Looper.getMainLooper()).post {
                if (subscriptionsListener != null) return@post
                val sm = appCtx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                    ?: return@post
                val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
                    override fun onSubscriptionsChanged() {
                        scheduleDebouncedEvaluate(appCtx)
                    }
                }
                subscriptionsListener = listener
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        sm.addOnSubscriptionsChangedListener(ContextCompat.getMainExecutor(appCtx), listener)
                    } else {
                        @Suppress("DEPRECATION")
                        sm.addOnSubscriptionsChangedListener(listener)
                    }
                }
            }
        }
    }

    fun unregisterSystemCallbacks(context: Context) {
        val appCtx = context.applicationContext
        debounceJob?.cancel()
        debounceJob = null
        simReceiver?.let { r ->
            runCatching { appCtx.unregisterReceiver(r) }
        }
        simReceiver = null
        subscriptionsListener?.let { l ->
            val sm = appCtx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            runCatching { sm?.removeOnSubscriptionsChangedListener(l) }
        }
        subscriptionsListener = null
    }
}
