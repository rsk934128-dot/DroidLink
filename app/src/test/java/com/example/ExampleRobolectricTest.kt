package com.example

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.data.remote.CloudHttpClient
import com.example.service.NotificationHelper
import com.example.service.RemoteSessionWatchdog
import com.example.service.ServiceStateBus
import com.example.service.WebPortalService
import com.example.ui.DroidLinkViewModel
import com.example.webrtc.WebRtcCapabilityHelper
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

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

    @Test
    fun `main activity cold launch when signed out renders auth screen without crashing`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        runBlocking { app.repository.clearLoggedInAccount() }

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        composeTestRule.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse(controller.get().isFinishing)
        composeTestRule.onNodeWithTag("google_sign_in_button").performScrollTo().assertIsDisplayed()

        controller.pause().stop().destroy()
    }

    @Test
    fun `main activity cold launch when signed in renders dashboard and starts host safely`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        runBlocking {
            app.repository.updateLoggedInAccount("signedin@gmail.com", "Signed In User")
        }

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val mainShadow = Shadows.shadowOf(Looper.getMainLooper())
        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            mainShadow.idle()
            composeTestRule.onAllNodesWithTag("nav_dashboard").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitForIdle()

        assertFalse(controller.get().isFinishing)
        assertTrue(ServiceStateBus.state.value.isAppInForeground)
        composeTestRule.onNodeWithTag("nav_dashboard").assertIsDisplayed()

        controller.pause().stop().destroy()
    }

    @Test
    fun `saved startup crash report dialog is shown on launch and clears when dismissed`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        runBlocking { app.repository.clearLoggedInAccount() }
        app.getSharedPreferences("droidlink_crash_diag", Context.MODE_PRIVATE)
            .edit()
            .putString("last_crash_summary", "IllegalStateException: Test crash diagnostics")
            .commit()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("startup_crash_report_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("crash_dialog_dismiss_button").performClick()
        composeTestRule.waitForIdle()

        assertNull(DroidLinkApp.peekLastCrashReport(app))
        controller.pause().stop().destroy()
    }

    @Test
    fun `webrtc capability helper safely guards hardware audio checks and emulator detection`() {
        assertTrue(
            WebRtcCapabilityHelper.isEmulatorEnvironment(
                fingerprint = "google/sdk_gphone64_x86_64/emu64xa:16/...",
                model = "sdk_gphone64_x86_64",
                manufacturer = "Google",
                brand = "google",
                device = "emu64xa",
                product = "sdk_gphone64_x86_64",
                hardware = "ranchu"
            )
        )
        assertFalse(
            WebRtcCapabilityHelper.isEmulatorEnvironment(
                fingerprint = "google/husky/husky:15/AP3A.241105.007:user/release-keys",
                model = "Pixel 8 Pro",
                manufacturer = "Google",
                brand = "google",
                device = "husky",
                product = "husky",
                hardware = "husky"
            )
        )

        val fallback = WebRtcCapabilityHelper.queryHardwareAudioCapabilities(
            aecCheck = { throw UnsatisfiedLinkError("no native audio lib in test") },
            nsCheck = { false }
        )
        assertEquals(false to false, fallback)

        val supported = WebRtcCapabilityHelper.queryHardwareAudioCapabilities(
            aecCheck = { true },
            nsCheck = { true }
        )
        assertEquals(true to true, supported)
    }

    @Test
    fun `webrtc ice server parser supports single, multi, turn credentials, and defaults`() {
        val defaultServers = WebRtcCapabilityHelper.defaultStunIceServers()
        assertTrue(defaultServers.size >= 4)

        assertTrue(WebRtcCapabilityHelper.parseIceServersJson(null).isEmpty())

        val arr = JSONArray().apply {
            put(JSONObject().apply {
                put("urls", "stun:stun.l.google.com:19302")
            })
            put(JSONObject().apply {
                put("urls", JSONArray().apply {
                    put("turn:relay.example.com:3478?transport=udp")
                    put("turns:relay.example.com:5349?transport=tcp")
                })
                put("username", "droidlink_user")
                put("credential", "secret_pass")
            })
            put(JSONObject()) // invalid entry without urls should be skipped
        }

        val parsed = WebRtcCapabilityHelper.parseIceServersJson(arr)
        assertEquals(2, parsed.size)
        assertEquals(listOf("stun:stun.l.google.com:19302"), parsed[0].urls)
        assertEquals(
            listOf(
                "turn:relay.example.com:3478?transport=udp",
                "turns:relay.example.com:5349?transport=tcp"
            ),
            parsed[1].urls
        )
        assertEquals("droidlink_user", parsed[1].username)
        assertEquals("secret_pass", parsed[1].password)

        // Ensure network-change cleanup does not throw
        CloudHttpClient.onNetworkChanged()
    }

    @Test
    fun `web console html includes mobile program sidebar drawer and toggle buttons`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val html = context.assets.open("web_console.html").bufferedReader().use { it.readText() }
        assertTrue(html.contains("id=\"mobileSidebarBtn\""))
        assertTrue(html.contains("id=\"mobileSidebarFab\""))
        assertTrue(html.contains("id=\"programSidebar\""))
        assertTrue(html.contains("id=\"sidebarBackdrop\""))
        assertTrue(html.contains("function toggleMobileSidebar()"))
        assertTrue(html.contains("function closeMobileSidebar()"))
        assertTrue(html.contains("id=\"installAppBtn\""))
        assertTrue(html.contains("href=\"/manifest.webmanifest\""))
        assertTrue(html.contains("function triggerInstallWebApp()"))
    }

    @Test
    fun `pwa manifest service worker and app icon assets are valid`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manifestRaw = context.assets.open("manifest.webmanifest").bufferedReader().use { it.readText() }
        val manifest = JSONObject(manifestRaw)
        assertEquals("DroidLink Console", manifest.getString("name"))
        assertEquals("standalone", manifest.getString("display"))
        assertTrue(manifest.getJSONArray("icons").length() >= 3)

        val swRaw = context.assets.open("sw.js").bufferedReader().use { it.readText() }
        assertTrue(swRaw.contains("self.addEventListener('fetch'"))

        listOf(
            "images/droidlink-icon-192.png",
            "images/droidlink-icon-512.png",
            "images/droidlink-apple-touch-icon.png",
            "images/droidlink-logo.jpg"
        ).forEach { assetPath ->
            val bytes = context.assets.open(assetPath).use { it.readBytes() }
            assertTrue("Expected non-empty asset for $assetPath", bytes.isNotEmpty())
        }
    }

    @Test
    fun `web consoles buffer early webrtc ice candidates and recover on disconnects`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val localHtml = context.assets.open("web_console.html").bufferedReader().use { it.readText() }
        assertTrue(localHtml.contains("function sendOrQueueLocalIce("))
        assertTrue(localHtml.contains("pendingLocalIce"))
        assertTrue(localHtml.contains("disconnectTimer"))
        assertTrue(localHtml.contains("stun2.l.google.com:19302"))
        assertTrue(localHtml.contains("statusFetchInFlight"))

        val vercelHtmlFile = listOf(
            File("vercel-web/public/index.html"),
            File("../vercel-web/public/index.html")
        ).firstOrNull { it.exists() }
        if (vercelHtmlFile != null) {
            val cloudHtml = vercelHtmlFile.readText()
            assertTrue(cloudHtml.contains("function shouldRetryPeer("))
            assertTrue(cloudHtml.contains("pendingLocalIce"))
            assertTrue(cloudHtml.contains("pendingRemoteIce"))
            assertTrue(cloudHtml.contains("disconnectTimer"))
            assertTrue(cloudHtml.contains("pollStatusInFlight"))
        }

        // Verify cloud activity tracking and explicit disconnect reset cleanly
        RemoteSessionWatchdog.onCloudViewerActivity()
        RemoteSessionWatchdog.onExplicitDisconnect(context)
        assertFalse(RemoteSessionWatchdog.hasActiveRemoteMedia())
    }

    @Test
    fun `qr scan classifier routes pairing codes, any web link, external uris, wifi, and text`() {
        val pairing = com.example.ui.screens.QrScanClassifier.classify(
            "droidlink://pair?url=https%3A%2F%2Fdroidlink-sage.vercel.app&email=user%40gmail.com&code=123456"
        )
        assertTrue(pairing is com.example.ui.screens.ScannedQrAction.DroidLinkPairing)
        val p = pairing as com.example.ui.screens.ScannedQrAction.DroidLinkPairing
        assertEquals("user@gmail.com", p.email)
        assertEquals("123456", p.code)

        val jsonPairing = com.example.ui.screens.QrScanClassifier.classify(
            """{"email":"Admin@gmail.com","code":"654321","url":"https://droidlink-sage.vercel.app"}"""
        )
        assertTrue(jsonPairing is com.example.ui.screens.ScannedQrAction.DroidLinkPairing)

        val httpsLink = com.example.ui.screens.QrScanClassifier.classify("HTTPS://youtube.com/watch?v=abc")
        assertTrue(httpsLink is com.example.ui.screens.ScannedQrAction.WebLink)
        assertEquals(
            "https://youtube.com/watch?v=abc",
            (httpsLink as com.example.ui.screens.ScannedQrAction.WebLink).normalizedUrl
        )

        val wwwLink = com.example.ui.screens.QrScanClassifier.classify("www.google.com/search?q=droidlink")
        assertTrue(wwwLink is com.example.ui.screens.ScannedQrAction.WebLink)
        assertEquals(
            "https://www.google.com/search?q=droidlink",
            (wwwLink as com.example.ui.screens.ScannedQrAction.WebLink).normalizedUrl
        )

        val bareDomain = com.example.ui.screens.QrScanClassifier.classify("example.com/promo")
        assertTrue(bareDomain is com.example.ui.screens.ScannedQrAction.WebLink)
        assertEquals(
            "https://example.com/promo",
            (bareDomain as com.example.ui.screens.ScannedQrAction.WebLink).normalizedUrl
        )

        val lanLink = com.example.ui.screens.QrScanClassifier.classify("192.168.1.42:8080")
        assertTrue(lanLink is com.example.ui.screens.ScannedQrAction.WebLink)
        assertEquals(
            "http://192.168.1.42:8080",
            (lanLink as com.example.ui.screens.ScannedQrAction.WebLink).normalizedUrl
        )

        val telUri = com.example.ui.screens.QrScanClassifier.classify("tel:+8801700000000")
        assertTrue(telUri is com.example.ui.screens.ScannedQrAction.ExternalUri)
        assertEquals("TEL", (telUri as com.example.ui.screens.ScannedQrAction.ExternalUri).schemeLabel)

        val wifi = com.example.ui.screens.QrScanClassifier.classify("WIFI:T:WPA;S:OfficeNet;P:pass1234;;")
        assertTrue(wifi is com.example.ui.screens.ScannedQrAction.WifiNetwork)
        val w = wifi as com.example.ui.screens.ScannedQrAction.WifiNetwork
        assertEquals("OfficeNet", w.ssid)
        assertEquals("pass1234", w.password)

        val plain = com.example.ui.screens.QrScanClassifier.classify("Hello DroidLink QR")
        assertTrue(plain is com.example.ui.screens.ScannedQrAction.PlainText)
    }

    @Test
    fun `qr scanner screen renders camera permission CTA, photo scan button, and manual pairing card`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        runBlocking {
            app.repository.updateLoggedInAccount("signedin@gmail.com", "Signed In User")
        }

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val mainShadow = Shadows.shadowOf(Looper.getMainLooper())
        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            mainShadow.idle()
            composeTestRule.onAllNodesWithTag("topbar_qr_scanner_button").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("topbar_qr_scanner_button").performClick()
        composeTestRule.waitForIdle()
        mainShadow.idle()

        composeTestRule.onNodeWithTag("qr_grant_camera_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("qr_pick_photo_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("toggle_qr_camera_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("manual_pair_connect_button").performScrollTo().assertIsDisplayed()

        controller.pause().stop().destroy()
    }

    @Test
    fun `rich text notes helper formats selections, parses blocks, and toggles checklists`() {
        val helper = com.example.ui.screens.RichTextNotesHelper
        val initial = TextFieldValue("Project deadline", TextRange(0, 7))
        val bolded = helper.applyFormat(initial, com.example.ui.screens.RichNoteFormat.BOLD)
        assertEquals("**Project** deadline", bolded.text)
        val unbolded = helper.applyFormat(bolded, com.example.ui.screens.RichNoteFormat.BOLD)
        assertEquals("Project deadline", unbolded.text)

        val bulleted = helper.applyFormat(
            TextFieldValue("Send contract", TextRange(0, 0)),
            com.example.ui.screens.RichNoteFormat.CHECKLIST
        )
        assertEquals("- [ ] Send contract", bulleted.text)

        val sample = """
            ## Key Points
            - Discussed **budget** and *timeline*
            - [ ] Send signed __proposal__
            - [x] Book follow-up
            > Confirm by Friday
        """.trimIndent()
        val blocks = helper.parseBlocks(sample)
        assertTrue(blocks[0] is com.example.ui.screens.RichNoteBlock.Heading)
        assertTrue(blocks[1] is com.example.ui.screens.RichNoteBlock.BulletItem)
        assertTrue(blocks[2] is com.example.ui.screens.RichNoteBlock.ChecklistItem)
        assertTrue(blocks[4] is com.example.ui.screens.RichNoteBlock.Quote)

        assertEquals(1 to 2, helper.countChecklistProgress(sample))
        val toggled = helper.toggleChecklistLine(sample, 2)
        assertEquals(2 to 2, helper.countChecklistProgress(toggled))

        val preview = helper.stripFormattingForPreview(sample)
        assertTrue(preview.contains("Key Points"))
        assertTrue(preview.contains("budget"))
        assertFalse(preview.contains("**"))

        val annotated = helper.parseInlineAnnotated(
            "Discussed **budget**, *timeline*, `Q4`",
            codeBackground = Color.DarkGray,
            codeForeground = Color.White
        )
        assertTrue(annotated.text.contains("budget"))
        assertTrue(annotated.spanStyles.size >= 3)
    }

    @Test
    fun `recordings screen expandable inline rich editor and modal persist summary notes`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val recId = runBlocking {
            app.repository.updateLoggedInAccount("signedin@gmail.com", "Signed In User")
            app.repository.insertRecording(
                com.example.data.model.CallRecordingEntity(
                    title = "Client Sync Call",
                    phoneNumber = "+8801711000000",
                    filePath = File(app.cacheDir, "dummy_call.m4a").absolutePath,
                    durationMs = 95_000L,
                    fileSizeBytes = 64_000L
                )
            )
        }

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val mainShadow = Shadows.shadowOf(Looper.getMainLooper())
        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            mainShadow.idle()
            composeTestRule.onAllNodesWithTag("dashboard_lazy_column").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_open_recordings_button"))
        composeTestRule.onNodeWithTag("dashboard_open_recordings_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        mainShadow.idle()

        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            mainShadow.idle()
            composeTestRule.onAllNodesWithTag("recordings_lazy_column").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            mainShadow.idle()
            runCatching {
                composeTestRule.onNodeWithTag("recordings_lazy_column")
                    .performScrollToNode(hasTestTag("toggle_notes_recording_$recId"))
                true
            }.getOrDefault(false)
        }

        // 1. Expand inline notes section and verify both inline editor and modal triggers appear
        composeTestRule.onNodeWithTag("toggle_notes_recording_$recId").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("recordings_lazy_column")
            .performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("edit_notes_recording_$recId").assertIsDisplayed()
        composeTestRule.onNodeWithTag("open_notes_modal_$recId").assertIsDisplayed()

        // 2. Open Rich Text Note Modal, insert summary template + bold text, preview, and save
        composeTestRule.onNodeWithTag("open_notes_modal_$recId").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rich_text_notes_modal").assertIsDisplayed()
        composeTestRule.onNodeWithTag("modal_fmt_template").performClick()
        composeTestRule.onNodeWithTag("modal_notes_editor_input")
            .performScrollTo()
            .performTextReplacement("## Key Summary\n- **Agreed** on Friday launch\n- [ ] Send invoice")
        composeTestRule.onNodeWithTag("modal_notes_mode_preview").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("modal_notes_preview_surface").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("modal_save_notes_button").performScrollTo().performClick()

        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            mainShadow.idle()
            runBlocking { app.repository.getRecordingById(recId)?.notes?.contains("**Agreed**") == true }
        }
        val saved = runBlocking { app.repository.getRecordingById(recId) }
        assertNotNull(saved)
        assertTrue(saved!!.notes.contains("- [ ] Send invoice"))

        controller.pause().stop().destroy()
    }

    @Test
    fun `wifi and sim network handover updates transport, increments networkEpoch, and resets http pools cleanly`() {
        val beforeEpoch = ServiceStateBus.state.value.networkEpoch
        ServiceStateBus.updateNetworkStatus(online = true, transport = "Wi-Fi", bumpEpoch = true)
        val afterWifi = ServiceStateBus.state.value
        assertTrue(afterWifi.isOnline)
        assertEquals("Wi-Fi", afterWifi.networkTransport)
        assertTrue(afterWifi.networkEpoch > beforeEpoch)

        ServiceStateBus.updateNetworkStatus(online = true, transport = "Cellular", bumpEpoch = true)
        val afterCell = ServiceStateBus.state.value
        assertTrue(afterCell.isOnline)
        assertEquals("Cellular", afterCell.networkTransport)
        assertEquals(afterWifi.networkEpoch + 1L, afterCell.networkEpoch)

        // Switching transport name later with bumpEpoch=false still increments epoch if epoch > 0
        ServiceStateBus.updateNetworkStatus(online = true, transport = "Wi-Fi", bumpEpoch = false)
        assertEquals(afterCell.networkEpoch + 1L, ServiceStateBus.state.value.networkEpoch)

        CloudHttpClient.onNetworkChanged()
    }

    @Test
    fun `remote session watchdog preserves camera during network handover grace`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.clearStartedServices()
        try {
            ServiceStateBus.updateCameraState(streaming = true)
            RemoteSessionWatchdog.markNetworkHandover()
            assertTrue(RemoteSessionWatchdog.isWithinHandoverGrace())
            assertTrue(RemoteSessionWatchdog.hasActiveRemoteMedia())

            RemoteSessionWatchdog.onWebRtcOfferStarted("camera", "sid-handover-1")
            RemoteSessionWatchdog.onWebRtcChannelDisconnected(
                context = app,
                channel = "camera",
                sessionId = "sid-handover-1",
                permanent = false
            )
            assertTrue(ServiceStateBus.state.value.isCameraStreaming)
            assertNull(shadowApp.peekNextStartedService())

            RemoteSessionWatchdog.onExplicitDisconnect(app, "Test cleanup")
            val stopIntent = shadowApp.nextStartedService
            assertNotNull(stopIntent)
            assertEquals(com.example.service.RemoteCameraService.ACTION_STOP, stopIntent?.action)
        } finally {
            ServiceStateBus.updateCameraState(streaming = false)
            shadowApp.clearStartedServices()
        }
    }

    @Test
    fun `background screen consent launch reports blocked state instead of silent false positive`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        ServiceStateBus.setAppInForeground(false)
        ServiceStateBus.updateScreenMonitorState(active = false)
        ServiceStateBus.setLastWebEvent(null)

        val launched = com.example.service.ScreenConsentActivity.launch(app)
        assertFalse(launched)
        val lastEv = ServiceStateBus.state.value.lastWebEvent.orEmpty()
        assertTrue(lastEv.contains("Screen Share", ignoreCase = true) || lastEv.contains("Accessibility", ignoreCase = true))
    }

    @Test
    fun `web consoles contain network handover recovery and transport telemetry hooks`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val html = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        assertTrue(html.contains("networkEpoch"))
        assertTrue(html.contains("networkTransport"))
        assertTrue(html.contains("handleLocalNetworkChange"))
        assertTrue(html.contains("schedulePortalBurst"))

        val vercelHtmlFile = listOf(
            File("vercel-web/public/index.html"),
            File("../vercel-web/public/index.html")
        ).firstOrNull { it.exists() }
        if (vercelHtmlFile != null) {
            val cloudHtml = vercelHtmlFile.readText()
            assertTrue(cloudHtml.contains("networkEpoch"))
            assertTrue(cloudHtml.contains("networkTransport"))
            assertTrue(cloudHtml.contains("handleClientNetworkChange"))
            assertTrue(cloudHtml.contains("schedulePollBurst"))
        }
    }

    @Test
    fun `web link favicons og preview metadata and local portal public icon routes work without auth`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        assertTrue(localHtml.contains("href=\"/favicon.ico\""))
        assertTrue(localHtml.contains("rel=\"apple-touch-icon\""))
        assertTrue(localHtml.contains("property=\"og:image\""))
        assertTrue(localHtml.contains("name=\"twitter:image\""))

        listOf(
            "favicon.ico",
            "images/favicon-16x16.png",
            "images/favicon-32x32.png",
            "images/favicon-48x48.png",
            "images/og-preview.jpg"
        ).forEach { path ->
            val bytes = app.assets.open(path).use { it.readBytes() }
            assertTrue("Expected non-empty asset $path", bytes.isNotEmpty())
        }

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            assertTrue(cloudHtml.contains("href=\"/favicon.ico\""))
            assertTrue(cloudHtml.contains("href=\"/apple-touch-icon.png\""))
            assertTrue(cloudHtml.contains("content=\"https://droidlink-sage.vercel.app/images/og-preview.jpg\""))
            assertTrue(cloudHtml.contains("name=\"twitter:card\""))

            val ogPreview = File(vercelRoot, "images/og-preview.jpg")
            assertTrue(ogPreview.exists())
            assertTrue("OG preview should stay under 300KB for WhatsApp/Messenger", ogPreview.length() in 1024..300_000)
            assertTrue(File(vercelRoot, "favicon.ico").length() > 0)
            assertTrue(File(vercelRoot, "apple-touch-icon.png").length() > 0)
            assertTrue(File(vercelRoot, "icons/favicon-16x16.png").length() > 0)
            assertTrue(File(vercelRoot, "icons/favicon-32x32.png").length() > 0)
            assertTrue(File(vercelRoot, "icons/favicon-48x48.png").length() > 0)
        }

        val server = com.example.web.LocalWebPortalServer(app, app.repository, app.webRtcHost)
        val startedUrl = server.start(0)
        val port = android.net.Uri.parse(startedUrl).port
        assertTrue("Expected bound ephemeral port, got $startedUrl", port > 0)
        try {
            fun request(path: String, method: String = "GET"): Triple<Int, String, ByteArray> {
                val conn = (java.net.URL("http://127.0.0.1:$port$path").openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                return try {
                    val code = conn.responseCode
                    val ct = conn.contentType.orEmpty()
                    val body = if (code in 200..299) {
                        conn.inputStream.use { it.readBytes() }
                    } else {
                        conn.errorStream?.use { it.readBytes() } ?: ByteArray(0)
                    }
                    Triple(code, ct, body)
                } finally {
                    conn.disconnect()
                }
            }

            val (icoCode, icoType, icoBytes) = request("/favicon.ico")
            assertEquals(200, icoCode)
            assertTrue("Expected image/x-icon, got $icoType", icoType.contains("image/x-icon"))
            assertTrue(icoBytes.isNotEmpty())

            val (headCode, headType, headBytes) = request("/favicon.ico", method = "HEAD")
            assertEquals(200, headCode)
            assertTrue(headType.contains("image/x-icon"))
            assertEquals(0, headBytes.size)

            val (appleCode, appleType, appleBytes) = request("/apple-touch-icon.png")
            assertEquals(200, appleCode)
            assertTrue(appleType.contains("image/png"))
            assertTrue(appleBytes.isNotEmpty())

            val (icon192Code, icon192Type, icon192Bytes) = request("/icons/icon-192.png")
            assertEquals(200, icon192Code)
            assertTrue(icon192Type.contains("image/png"))
            assertTrue(icon192Bytes.isNotEmpty())

            val (ogCode, ogType, ogBytes) = request("/images/og-preview.jpg")
            assertEquals(200, ogCode)
            assertTrue(ogType.contains("image/jpeg"))
            assertTrue(ogBytes.isNotEmpty())

            val (htmlCode, _, htmlBytes) = request("/")
            assertEquals(200, htmlCode)
            val servedHtml = String(htmlBytes, Charsets.UTF_8)
            assertTrue(
                "Local portal HTML should rewrite og:image to request host",
                servedHtml.contains("content=\"http://127.0.0.1:$port/images/og-preview.jpg\"")
            )
        } finally {
            server.stop()
        }
    }

    @Test
    fun `file manager includes animated progress bar and spinner for uploads and downloads`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        listOf(
            "id=\"fmTransferBanner\"",
            "id=\"fmTransferSpinner\"",
            "id=\"fmTransferBar\"",
            "id=\"fmUploadBtn\"",
            "@keyframes fm-spin",
            "@keyframes fm-shimmer",
            "@keyframes fm-indeterminate",
            "function startFmTransfer(",
            "function updateFmTransfer(",
            "function finishFmTransfer(",
            "function uploadJsonWithProgress(",
            "async function downloadFmFile(",
            "res.body.getReader"
        ).forEach { token ->
            assertTrue("Local console missing File Manager progress token: $token", localHtml.contains(token))
        }

        val vercelHtmlFile = listOf(
            File("vercel-web/public/index.html"),
            File("../vercel-web/public/index.html")
        ).firstOrNull { it.exists() }
        if (vercelHtmlFile != null) {
            val cloudHtml = vercelHtmlFile.readText()
            listOf(
                "id=\"fmTransferBanner\"",
                "id=\"fmTransferSpinner\"",
                "id=\"fmTransferBar\"",
                "id=\"fmUploadBtn\"",
                "@keyframes fm-spin",
                "@keyframes fm-shimmer",
                "@keyframes fm-indeterminate",
                "function startFmTransfer(",
                "function updateFmTransfer(",
                "function finishFmTransfer(",
                "function callFileRpcWithProgress(",
                "async function downloadFmFile("
            ).forEach { token ->
                assertTrue("Vercel console missing File Manager progress token: $token", cloudHtml.contains(token))
            }
        }
    }

    @Test
    fun `opened websites include instant svg favicon, lightweight brand logo with fallback, and resilient v3 sw`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        assertTrue(localHtml.contains("rel=\"icon\" type=\"image/svg+xml\" href=\"data:image/svg+xml,"))
        assertTrue(localHtml.contains("src=\"/images/droidlink-icon-192.png\""))
        assertTrue(localHtml.contains("onerror=\"this.onerror=null;this.src='data:image/svg+xml,"))
        assertTrue(localHtml.contains("url(\"data:image/svg+xml,"))

        val localSw = app.assets.open("sw.js").bufferedReader().use { it.readText() }
        assertTrue(localSw.contains("droidlink-pwa-v3"))
        assertTrue(localSw.contains("Promise.allSettled"))

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            assertTrue(cloudHtml.contains("rel=\"icon\" type=\"image/svg+xml\" href=\"data:image/svg+xml,"))
            assertTrue(cloudHtml.contains("src=\"/icons/icon-192.png\""))
            assertTrue(cloudHtml.contains("onerror=\"this.onerror=null;this.src='data:image/svg+xml,"))
            assertTrue(cloudHtml.contains("url(\"data:image/svg+xml,"))

            val cloudSw = File(vercelRoot, "sw.js").readText()
            assertTrue(cloudSw.contains("droidlink-pwa-v3"))
            assertTrue(cloudSw.contains("Promise.allSettled"))
        }
    }

    @Test
    fun `web consoles and pwa manifests support installing on both mobile devices and computers`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        listOf(
            "id=\"installAppBtn\"",
            "id=\"sidebarInstallAppBtn\"",
            "id=\"heroInstallAppBtn\"",
            "id=\"installGuideModal\"",
            "id=\"installTabDesktop\"",
            "id=\"installTabMobile\"",
            "id=\"modalDirectInstallBtn\"",
            "function copyInstallAppUrl(",
            "function triggerDeferredInstallPrompt(",
            "function triggerInstallWebApp()"
        ).forEach { token ->
            assertTrue("Local console missing install token: $token", localHtml.contains(token))
        }

        val localManifest = JSONObject(app.assets.open("manifest.webmanifest").bufferedReader().use { it.readText() })
        assertFalse(localManifest.optBoolean("prefer_related_applications", true))
        assertTrue(localManifest.has("display_override"))

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            listOf(
                "id=\"pwaInstallBtn\"",
                "id=\"sidebarInstallAppBtn\"",
                "id=\"heroInstallAppBtn\"",
                "id=\"installGuideModal\"",
                "id=\"installTabDesktop\"",
                "id=\"installTabMobile\"",
                "id=\"modalDirectInstallBtn\"",
                "function copyInstallAppUrl(",
                "function triggerDeferredInstallPrompt(",
                "async function installPwaApp()"
            ).forEach { token ->
                assertTrue("Vercel console missing install token: $token", cloudHtml.contains(token))
            }
            assertFalse(
                "Vercel install button should stay visible by default for both desktop and mobile",
                cloudHtml.contains("id=\"pwaInstallBtn\" style=\"display:none;\"")
            )

            val cloudManifest = JSONObject(File(vercelRoot, "manifest.webmanifest").readText())
            assertFalse(cloudManifest.optBoolean("prefer_related_applications", true))
            assertTrue(cloudManifest.has("display_override"))
            assertTrue(cloudManifest.getJSONArray("screenshots").length() >= 2)
        }
    }
}
