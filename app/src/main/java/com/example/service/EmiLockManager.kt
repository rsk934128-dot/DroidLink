package com.example.service

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.DroidLinkApp
import com.example.data.prefs.AppSettings
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EmiLockManager {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w("EmiLockManager", "Unhandled EMI lock error", err)
        }
    )

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
    }

    fun todayDateString(): String {
        return synchronized(dateFormat) {
            dateFormat.format(Date())
        }
    }

    fun isValidDueDate(dueDate: String): Boolean {
        val cleaned = dueDate.trim()
        if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(cleaned)) return false
        return synchronized(dateFormat) {
            runCatching { dateFormat.parse(cleaned) != null }.getOrDefault(false)
        }
    }

    fun isDueDatePassed(dueDate: String): Boolean {
        val cleaned = dueDate.trim()
        if (!isValidDueDate(cleaned)) return false
        val today = todayDateString()
        return today > cleaned
    }

    fun shouldAutoLockNow(settings: AppSettings): Boolean {
        if (!settings.emiEnabled) return false
        if (settings.emiStatus.equals("PAID", ignoreCase = true)) return false
        return isDueDatePassed(settings.emiDueDate)
    }

    fun syncBusFromSettings(settings: AppSettings) {
        val derivedStatus = when {
            !settings.emiEnabled && !settings.emiLocked -> "INACTIVE"
            settings.emiLocked -> "LOCKED"
            settings.emiStatus.equals("PAID", ignoreCase = true) -> "PAID"
            isDueDatePassed(settings.emiDueDate) && settings.emiEnabled -> "OVERDUE"
            else -> settings.emiStatus.ifBlank { "ACTIVE" }
        }
        ServiceStateBus.updateEmiState(
            enabled = settings.emiEnabled,
            locked = settings.emiLocked,
            status = derivedStatus,
            customerName = settings.emiCustomerName,
            imei = settings.emiImei,
            dueDate = settings.emiDueDate,
            dueAmount = settings.emiDueAmount,
            paymentDetails = settings.emiPaymentDetails,
            supportPhone = settings.emiSupportPhone,
            lastPaymentAt = settings.emiLastPaymentAt
        )
    }

    suspend fun evaluateAndEnforce(context: Context) {
        val app = context.applicationContext as? DroidLinkApp ?: return
        val settings = app.repository.getSettings()
        val overdue = shouldAutoLockNow(settings)

        if (overdue && (!settings.emiLocked || !settings.emiStatus.equals("LOCKED", ignoreCase = true))) {
            app.repository.setEmiLockState(locked = true, status = "LOCKED")
            val updated = app.repository.getSettings()
            syncBusFromSettings(updated)
            ServiceStateBus.addAdminAudit("EMI Auto-Lock triggered (Due: ${updated.emiDueDate})")
            ServiceStateBus.setLastWebEvent("EMI Kiosk Auto-Locked (Due ${updated.emiDueDate})")
            launchKioskLockScreen(context, updated)
        } else if (settings.emiLocked) {
            syncBusFromSettings(settings)
            if (!EmiKioskLockActivity.isShowing) {
                launchKioskLockScreen(context, settings)
            }
        } else {
            syncBusFromSettings(settings)
            NotificationHelper.cancelEmiLockNotification(context)
            if (EmiKioskLockActivity.isShowing) {
                EmiKioskLockActivity.unlockAndClose()
            }
        }
    }

    suspend fun triggerManualKioskLock(context: Context) {
        val app = context.applicationContext as? DroidLinkApp ?: return
        app.repository.setEmiLockState(locked = true, status = "LOCKED")
        val updated = app.repository.getSettings()
        syncBusFromSettings(updated)
        ServiceStateBus.addAdminAudit("EMI Kiosk Payment Screen locked by Admin")
        ServiceStateBus.setLastWebEvent("EMI Kiosk Payment Screen Locked")
        launchKioskLockScreen(context, updated)
    }

    suspend fun markPaidAndUnlock(context: Context, nextDueDate: String? = null) {
        val app = context.applicationContext as? DroidLinkApp ?: return
        app.repository.markEmiPaidAndUnlock(nextDueDate)
        val updated = app.repository.getSettings()
        syncBusFromSettings(updated)
        NotificationHelper.cancelEmiLockNotification(context)
        EmiKioskLockActivity.unlockAndClose()
        ServiceStateBus.addAdminAudit(
            if (nextDueDate.isNullOrBlank()) "EMI marked PAID & device unlocked"
            else "EMI marked PAID & unlocked (Next due: $nextDueDate)"
        )
        ServiceStateBus.setLastWebEvent("EMI Paid — Device Auto-Unlocked")
    }

    fun launchKioskLockScreen(context: Context, settings: AppSettings) {
        val appContext = context.applicationContext
        val title = if (settings.useBengaliUi) {
            "কিস্তি (EMI) বকেয়া — পেমেন্ট লক"
        } else {
            "EMI Payment Overdue — Device Locked"
        }
        val amountText = settings.emiDueAmount.ifBlank { "Pending EMI" }
        val customerText = settings.emiCustomerName.ifBlank { "Customer" }
        val body = "$customerText • Due: $amountText (${settings.emiDueDate.ifBlank { "Overdue" }})"
        NotificationHelper.showEmiLockNotification(appContext, title, body)

        val lockIntent = Intent(appContext, EmiKioskLockActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }

        val a11y = RemoteControlAccessibilityService.instance
        if (a11y != null) {
            val launched = runCatching { a11y.startActivity(lockIntent) }.isSuccess
            if (launched) return
        }
        runCatching { appContext.startActivity(lockIntent) }
    }

    fun triggerEvaluateAsync(context: Context) {
        scope.launch {
            runCatching { evaluateAndEnforce(context) }
        }
    }
}
