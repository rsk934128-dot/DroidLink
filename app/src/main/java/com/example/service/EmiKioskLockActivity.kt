package com.example.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Emergency
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.DroidLinkApp
import com.example.data.prefs.AppSettings
import com.example.ui.theme.DroidLinkTheme
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

class EmiKioskLockActivity : ComponentActivity() {

    companion object {
        @Volatile
        var isShowing: Boolean = false
            private set

        @Volatile
        private var activeRef: WeakReference<EmiKioskLockActivity>? = null

        fun unlockAndClose() {
            val activity = activeRef?.get() ?: return
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    DroidLinkDeviceAdminReceiver.exitKioskLockTask(activity)
                    runCatching { activity.finishAndRemoveTask() }
                        .onFailure { runCatching { activity.finish() } }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureKioskWindow()

        activeRef = WeakReference(this)
        isShowing = true

        // Block hardware Back button while Kiosk lock is active
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Intentionally blocked during EMI overdue kiosk lock
            }
        })

        setContent {
            val app = application as DroidLinkApp
            val settings by app.repository.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
            val liveState by ServiceStateBus.state.collectAsStateWithLifecycle()
            var hasSeenLocked by remember { mutableStateOf(false) }

            LaunchedEffect(settings.emiLocked, liveState.isEmiLocked) {
                val currentlyLocked = settings.emiLocked || liveState.isEmiLocked
                if (currentlyLocked) {
                    hasSeenLocked = true
                } else if (hasSeenLocked || settings.emiStatus.equals("PAID", ignoreCase = true)) {
                    DroidLinkDeviceAdminReceiver.exitKioskLockTask(this@EmiKioskLockActivity)
                    finishAndRemoveTask()
                }
            }

            DroidLinkTheme(darkTheme = true) {
                EmiKioskPaymentScreen(
                    settings = settings,
                    onEmergencyCall = { launchEmergencyDialer() },
                    onCallSeller = { phone -> launchDialer(phone) },
                    onCopyPaymentDetails = { details ->
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("EMI Payment Details", details))
                        Toast.makeText(
                            this@EmiKioskLockActivity,
                            if (settings.useBengaliUi) "পেমেন্ট তথ্য কপি হয়েছে" else "Payment info copied",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onCheckUnlock = {
                        EmiLockManager.triggerEvaluateAsync(this@EmiKioskLockActivity)
                        if (settings.emiLocked) {
                            Toast.makeText(
                                this@EmiKioskLockActivity,
                                if (settings.useBengaliUi) "এখনও পেমেন্ট নিশ্চিত হয়নি — এডমিন প্যানেল থেকে পরিশোধ করুন"
                                else "Payment still pending — mark Paid from Admin Panel",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onAdminPinUnlock = {
                        DroidLinkDeviceAdminReceiver.exitKioskLockTask(this@EmiKioskLockActivity)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        activeRef = WeakReference(this)
        isShowing = true
        hideSystemBarsImmersive()
        DroidLinkDeviceAdminReceiver.enterKioskLockTask(this)
    }

    override fun onDestroy() {
        isShowing = false
        if (activeRef?.get() == this) {
            activeRef = null
        }
        super.onDestroy()
    }

    private fun configureKioskWindow() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        hideSystemBarsImmersive()
    }

    private fun hideSystemBarsImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun launchEmergencyDialer() {
        val emergencyDialer = runCatching {
            startActivity(Intent("com.android.phone.EmergencyDialer.DIAL").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.isSuccess
        if (emergencyDialer) return

        runCatching {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:999")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }

    private fun launchDialer(phone: String) {
        val cleaned = phone.trim()
        if (cleaned.isBlank()) return
        runCatching {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
}

@Composable
private fun EmiKioskPaymentScreen(
    settings: AppSettings,
    onEmergencyCall: () -> Unit,
    onCallSeller: (String) -> Unit,
    onCopyPaymentDetails: (String) -> Unit,
    onCheckUnlock: () -> Unit,
    onAdminPinUnlock: () -> Unit
) {
    val useBn = settings.useBengaliUi
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    var showPinDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F17))
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color(0x33FF4D4F)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "EMI Device Locked",
                    tint = Color(0xFFFF5A5F),
                    modifier = Modifier.size(38.dp)
                )
            }

            Text(
                text = if (useBn) "কিস্তি (EMI) বকেয়া — ফোন লক করা হয়েছে"
                else "EMI PAYMENT OVERDUE — DEVICE LOCKED",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFF6B6B),
                textAlign = TextAlign.Center
            )

            Text(
                text = if (useBn) {
                    "নির্ধারিত কিস্তির তারিখ অতিক্রম করায় এই ডিভাইসটি সাময়িকভাবে লক করা হয়েছে। টাকা পরিশোধ করলে এডমিন প্যানেল থেকেই ডিভাইসটি স্বয়ংক্রিয়ভাবে আনলক হবে।"
                } else {
                    "This device is locked due to an overdue installment. Once payment is confirmed, the device unlocks automatically from the Admin Panel."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFCBD5E1),
                textAlign = TextAlign.Center
            )

            // Overdue Amount Highlight Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF1B1420),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Payments,
                            contentDescription = "Due Amount",
                            tint = Color(0xFFFBBF24)
                        )
                        Text(
                            text = if (useBn) "বকেয়া কিস্তির পরিমাণ" else "OVERDUE AMOUNT",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFFFBBF24)
                        )
                    }
                    Text(
                        text = settings.emiDueAmount.ifBlank {
                            if (useBn) "বিক্রেতার সাথে যোগাযোগ করুন" else "Contact Seller"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    if (settings.emiDueDate.isNotBlank()) {
                        Text(
                            text = if (useBn) "শেষ তারিখ ছিল: ${settings.emiDueDate}"
                            else "Due Date: ${settings.emiDueDate}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFFF8A8A)
                        )
                    }
                }
            }

            // Customer & Device Contract Details
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF141B27),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KioskDetailRow(
                        label = if (useBn) "গ্রাহকের নাম" else "Customer Name",
                        value = settings.emiCustomerName.ifBlank { "—" }
                    )
                    HorizontalDivider(color = Color(0xFF233044))
                    KioskDetailRow(
                        label = "IMEI / Device ID",
                        value = settings.emiImei.ifBlank { settings.deviceId.ifBlank { "—" } },
                        monospace = true
                    )
                    HorizontalDivider(color = Color(0xFF233044))
                    Text(
                        text = if (useBn) "টাকা পাঠানোর তথ্য (bKash / Nagad / Bank):"
                        else "Payment Instructions:",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF94A3B8)
                    )
                    Text(
                        text = settings.emiPaymentDetails.ifBlank {
                            if (useBn) "পেমেন্ট নাম্বারের জন্য বিক্রেতার সাথে যোগাযোগ করুন।"
                            else "Contact your seller for payment instructions."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                    if (settings.emiPaymentDetails.isNotBlank()) {
                        OutlinedButton(
                            onClick = { onCopyPaymentDetails(settings.emiPaymentDetails) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("emi_kiosk_copy_payment_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy Payment Info",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (useBn) "পেমেন্ট তথ্য কপি করুন" else "Copy Payment Info")
                        }
                    }
                }
            }

            // Action Buttons
            if (settings.emiSupportPhone.isNotBlank()) {
                Button(
                    onClick = { onCallSeller(settings.emiSupportPhone) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("emi_kiosk_call_seller_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = "Call Seller",
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (useBn) "বিক্রেতাকে কল করুন (${settings.emiSupportPhone})"
                        else "Call Seller (${settings.emiSupportPhone})",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Button(
                onClick = onEmergencyCall,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("emi_kiosk_emergency_call_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFD92D20),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Emergency,
                    contentDescription = "Emergency Call Only",
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (useBn) "জরুরি কল (Emergency Call Only)" else "Emergency Call Only",
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onCheckUnlock,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("emi_kiosk_refresh_status_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Check Payment Unlock",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (useBn) "আনলক চেক" else "Check Unlock")
                }

                if (settings.adminLockPin.isNotBlank()) {
                    OutlinedButton(
                        onClick = { showPinDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("emi_kiosk_admin_pin_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LockOpen,
                            contentDescription = "Admin PIN Unlock",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (useBn) "এডমিন পিন" else "Admin PIN")
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = {
                showPinDialog = false
                pinInput = ""
                pinError = null
            },
            title = {
                Text(if (useBn) "এডমিন পিন দিয়ে আনলক" else "Unlock with Admin PIN")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            pinInput = it.filter { ch -> ch.isDigit() }.take(6)
                            pinError = null
                        },
                        label = { Text(if (useBn) "এডমিন পিন" else "Admin PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        isError = pinError != null,
                        supportingText = pinError?.let { err -> { Text(err) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("emi_kiosk_pin_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (pinInput == settings.adminLockPin) {
                            showPinDialog = false
                            onAdminPinUnlock()
                            scope.launch {
                                EmiLockManager.markPaidAndUnlock(context)
                            }
                        } else {
                            pinError = if (useBn) "পিন মেলেনি" else "Incorrect PIN"
                        }
                    },
                    modifier = Modifier.testTag("emi_kiosk_pin_confirm_button")
                ) {
                    Text(if (useBn) "আনলক" else "Unlock")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPinDialog = false
                        pinInput = ""
                        pinError = null
                    }
                ) {
                    Text(if (useBn) "বাতিল" else "Cancel")
                }
            }
        )
    }
}

@Composable
private fun KioskDetailRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF94A3B8)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            color = Color.White,
            textAlign = TextAlign.End
        )
    }
}
