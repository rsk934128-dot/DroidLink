package com.example

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.service.NotificationHelper
import com.example.service.ServiceStateBus
import com.example.service.WebPortalService
import com.example.ui.DroidLinkViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("DroidLink", appName)
    }

    @Test
    fun `offline gmail login updates session without crashing`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val vm = DroidLinkViewModel(app)
        val resultDeferred = CompletableDeferred<Result<String>>()

        vm.authenticateWithGmailPassword(
            email = "tester@gmail.com",
            password = "password123",
            isRegister = true,
            vercelUrl = "https://droidlink-sage.vercel.app/",
            skipWebsiteCheck = true
        ) { res ->
            resultDeferred.complete(res)
        }

        val deadline = System.currentTimeMillis() + 15_000L
        val mainShadow = Shadows.shadowOf(Looper.getMainLooper())
        while (!resultDeferred.isCompleted && System.currentTimeMillis() < deadline) {
            mainShadow.idle()
            Thread.sleep(25L)
        }
        mainShadow.idle()

        assertTrue("Expected offline gmail login callback to complete within timeout", resultDeferred.isCompleted)
        val outcome = runBlocking { resultDeferred.await() }
        assertTrue(outcome.isSuccess)
        assertEquals("tester@gmail.com", outcome.getOrNull())

        val settings = runBlocking { app.repository.getSettings() }
        assertEquals("tester@gmail.com", settings.loggedInAccountEmail)
    }

    @Test
    fun `web portal service start and refresh capabilities handle lifecycle safely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = Robolectric.buildService(WebPortalService::class.java).create()
        val service = controller.get()

        service.onStartCommand(
            Intent(context, WebPortalService::class.java).setAction(WebPortalService.ACTION_START),
            0,
            1
        )
        assertTrue(WebPortalService.isServiceActive)

        service.onStartCommand(
            Intent(context, WebPortalService::class.java).setAction(WebPortalService.ACTION_REFRESH_CAPS),
            0,
            2
        )

        service.onStartCommand(
            Intent(context, WebPortalService::class.java).setAction(WebPortalService.ACTION_STOP),
            0,
            3
        )
        assertFalse(WebPortalService.isServiceActive)
        assertFalse(ServiceStateBus.state.value.isPortalRunning)

        controller.destroy()
    }

    @Test
    fun `notification helper builds fallback notification cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NotificationHelper.ensureChannel(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val silentChannel = manager.getNotificationChannel(NotificationHelper.SILENT_BG_CHANNEL_ID)
        assertNotNull(silentChannel)
        assertTrue(
            "Foreground service channel importance must be at least IMPORTANCE_LOW",
            silentChannel!!.importance >= android.app.NotificationManager.IMPORTANCE_LOW
        )
        val notif = NotificationHelper.buildMinimalFallbackNotification(context)
        assertNotNull(notif)
    }

    @Test
    fun `rapid web portal start calls and crash diagnostics handle cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WebPortalService.start(context, fromBackground = false)
        WebPortalService.start(context, fromBackground = false)

        assertEquals(null, DroidLinkApp.peekLastCrashReport(context))
        DroidLinkApp.clearLastCrashReport(context)
    }
}
