package com.example.service

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle

class ProvisioningComplianceActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val action = intent?.action.orEmpty()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            action == DevicePolicyManager.ACTION_GET_PROVISIONING_MODE
        ) {
            val result = Intent().apply {
                putExtra(
                    DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                    DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
                )
            }
            setResult(RESULT_OK, result)
            finish()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            action == DevicePolicyManager.ACTION_ADMIN_POLICY_COMPLIANCE
        ) {
            val extras = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(
                    DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE,
                    PersistableBundle::class.java
                )
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
            }
            DroidLinkDeviceAdminReceiver.applyProvisionedExtras(applicationContext, extras)
            DroidLinkDeviceAdminReceiver.setAntiBypassLock(applicationContext, true)
            DroidLinkDeviceAdminReceiver.setLockScreenNotice(
                applicationContext,
                "Managed Device — Protected by DroidLink Admin"
            )
            setResult(RESULT_OK)
            finish()
            return
        }

        setResult(RESULT_OK)
        finish()
    }
}
