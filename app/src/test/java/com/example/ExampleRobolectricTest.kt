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
import com.example.service.BatteryHistoryTracker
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
        listOf(
            "id=\"mobileSidebarBtn\"",
            "id=\"mobileSidebarFab\"",
            "id=\"programSidebar\"",
            "id=\"sidebarBackdrop\"",
            "class=\"sidebar-group-label\"",
            "function toggleMobileSidebar()",
            "function closeMobileSidebar()",
            "id=\"installAppBtn\"",
            "href=\"/manifest.webmanifest\"",
            "function triggerInstallWebApp()"
        ).forEach { token ->
            assertTrue("Local web_console.html missing mobile sidebar token: $token", html.contains(token))
        }

        val vercelHtmlFile = listOf(
            File("vercel-web/public/index.html"),
            File("../vercel-web/public/index.html")
        ).firstOrNull { it.exists() }
        if (vercelHtmlFile != null) {
            val cloudHtml = vercelHtmlFile.readText()
            listOf(
                "id=\"mobileSidebarBtn\"",
                "id=\"mobileSidebarFab\"",
                "id=\"programSidebar\"",
                "id=\"sidebarBackdrop\"",
                "class=\"sidebar-group-label\"",
                "function toggleMobileSidebar()",
                "function closeMobileSidebar()",
                "function openMobileSidebar()",
                "function syncMobileSidebarActiveLabel("
            ).forEach { token ->
                assertTrue("Vercel index.html missing mobile sidebar token: $token", cloudHtml.contains(token))
            }
        }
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
        composeTestRule.onNodeWithTag("toggle_notes_recording_$recId").performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            mainShadow.idle()
            composeTestRule.onAllNodesWithTag("edit_notes_recording_$recId").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("recordings_lazy_column")
            .performScrollToNode(hasTestTag("edit_notes_recording_$recId"))
        composeTestRule.waitForIdle()
        val editBtnDisplayed = runCatching {
            composeTestRule.onNodeWithTag("edit_notes_recording_$recId").assertIsDisplayed()
            true
        }.getOrDefault(false)
        if (!editBtnDisplayed) {
            repeat(3) {
                composeTestRule.onNodeWithTag("recordings_lazy_column").performTouchInput { swipeUp() }
                composeTestRule.waitForIdle()
                if (runCatching {
                        composeTestRule.onNodeWithTag("edit_notes_recording_$recId").assertIsDisplayed()
                    }.isSuccess
                ) {
                    return@repeat
                }
            }
        }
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
        assertTrue(localSw.contains("droidlink-pwa-v4"))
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
            assertTrue(cloudSw.contains("droidlink-pwa-v4"))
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

    @Test
    fun `repository persists and clears cloudAccountProof safely`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()

        app.repository.updateCloudAccountProof("proof_payload.sig_value")
        val saved = app.repository.getSettings()
        assertEquals("proof_payload.sig_value", saved.cloudAccountProof)

        app.repository.clearLoggedInAccount()
        val cleared = app.repository.getSettings()
        assertEquals("", cleared.cloudAccountProof)
    }

    @Test
    fun `cloud and local consoles include camera relay fallback, videoWidth frame gate, and visibility reconnect`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        assertTrue(localHtml.contains("videoEl.videoWidth"))
        assertTrue(localHtml.contains("resumePortalConnectionOnActive"))

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            listOf(
                "id=\"cameraFallbackImg\"",
                "fetchCameraFallbackFrame",
                "startCameraFallbackPoller",
                "videoEl.videoWidth",
                "resumeCloudConnectionOnActive"
            ).forEach { token ->
                assertTrue("Vercel console missing SIM camera/reconnect token: $token", cloudHtml.contains(token))
            }
        }
    }

    @Test
    fun `battery history tracker records transitions, prunes 24h window, and serializes cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        BatteryHistoryTracker.clearHistory(context)

        val now = 1_760_000_000_000L
        val over24hAgo = now - BatteryHistoryTracker.WINDOW_MS - 60_000L

        BatteryHistoryTracker.recordSample(context, 95, false, over24hAgo)
        BatteryHistoryTracker.recordSample(context, 80, false, now - 6 * 3600_000L)
        // Same pct & charging within 5 min should not duplicate
        BatteryHistoryTracker.recordSample(context, 80, false, now - 6 * 3600_000L + 30_000L)
        // Charging transition should record even at same pct
        BatteryHistoryTracker.recordSample(context, 80, true, now - 5 * 3600_000L)
        // Percentage increase while charging should record
        BatteryHistoryTracker.recordSample(context, 92, true, now - 4 * 3600_000L)
        // Steady sample >= 5 min later should record
        BatteryHistoryTracker.recordSample(context, 92, true, now - 3 * 3600_000L)

        val history = BatteryHistoryTracker.getHistory(context, now)
        assertEquals(4, history.size)
        assertEquals(80, history[0].pct)
        assertFalse(history[0].charging)
        assertEquals(80, history[1].pct)
        assertTrue(history[1].charging)
        assertEquals(92, history[2].pct)
        assertEquals(92, history[3].pct)

        val arr = BatteryHistoryTracker.toJsonArray(context, nowMs = now)
        assertEquals(4, arr.length())
        assertEquals(92, arr.getJSONObject(3).getInt("pct"))

        BatteryHistoryTracker.clearHistory(context)
    }

    @Test
    fun `device diagnostics tabs include recharts 24h battery consumption chart and vendor bundle`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val vendorJs = app.assets.open("vendor/battery-recharts.min.js").bufferedReader().use { it.readText() }
        assertTrue("Local vendor Recharts bundle should not be empty", vendorJs.length > 50_000)

        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        listOf(
            "/vendor/battery-recharts.min.js",
            "id=\"batteryHistoryCard\"",
            "id=\"batteryHistoryChartMount\"",
            "BatteryHistoryRechartsView",
            "AreaChart",
            "ResponsiveContainer",
            "ReferenceLine",
            "batteryChargingPulse",
            ".pill.charging"
        ).forEach { token ->
            assertTrue("Local console missing Recharts battery chart token: $token", localHtml.contains(token))
        }

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudVendor = File(vercelRoot, "vendor/battery-recharts.min.js")
            assertTrue("Vercel vendor Recharts bundle must exist", cloudVendor.exists() && cloudVendor.length() > 50_000)

            val cloudHtml = File(vercelRoot, "index.html").readText()
            listOf(
                "/vendor/battery-recharts.min.js",
                "id=\"batteryHistoryCard\"",
                "id=\"batteryHistoryChartMount\"",
                "BatteryHistoryRechartsView",
                "AreaChart",
                "ResponsiveContainer",
                "ReferenceLine",
                "batteryChargingPulse",
                ".pill.charging"
            ).forEach { token ->
                assertTrue("Vercel console missing Recharts battery chart token: $token", cloudHtml.contains(token))
            }
        }
    }

    @Test
    fun `offline call recording recovery and queued upload with accountProof work end-to-end`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val capabilities = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(capabilities).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowCm.setNetworkCapabilities(cm.activeNetwork, capabilities)

        val audioFile = File(app.repository.recordingsDir(), "offline_test_${System.currentTimeMillis()}.m4a")
        audioFile.writeBytes("FAKE_AAC_AUDIO_BYTES".toByteArray())

        // Insert a crashed/orphaned RECORDING row older than 4s and a stale UPLOADING row
        val oldCreatedAt = System.currentTimeMillis() - 10_000L
        val insertedId = app.repository.insertRecording(
            com.example.data.model.CallRecordingEntity(
                title = "Offline GSM Test",
                phoneNumber = "+8801712345678",
                callMode = com.example.data.model.CallMode.OFFLINE_GSM.name,
                filePath = audioFile.absolutePath,
                durationMs = 8_500L,
                fileSizeBytes = audioFile.length(),
                createdAt = oldCreatedAt,
                syncStatus = com.example.data.model.SyncStatus.RECORDING.name
            )
        )

        val recovered = app.repository.syncManager.recoverStuckRecordings(isCurrentlyRecording = false)
        assertTrue("Expected orphaned offline recording to be recovered", recovered >= 1)
        val afterRecover = app.repository.getRecordingById(insertedId)
        assertEquals(com.example.data.model.SyncStatus.PENDING.name, afterRecover?.syncStatus)

        // Spin up a minimal HTTP server to capture headers and body when syncAllPending runs
        val server = java.net.ServerSocket(0)
        val port = server.localPort
        val capturedRequest = CompletableDeferred<String>()
        val acceptThread = Thread {
            runCatching {
                server.accept().use { sock ->
                    val input = sock.getInputStream()
                    val buf = ByteArray(16384)
                    val read = input.read(buf)
                    val reqText = if (read > 0) String(buf, 0, read, Charsets.UTF_8) else ""
                    capturedRequest.complete(reqText)
                    val jsonBody = """{"ok":true,"id":"$insertedId","url":"http://127.0.0.1:$port/api/recordings?action=audio&id=$insertedId"}"""
                    val response = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${jsonBody.length}\r\nConnection: close\r\n\r\n$jsonBody"
                    sock.getOutputStream().write(response.toByteArray(Charsets.UTF_8))
                    sock.getOutputStream().flush()
                }
            }
        }
        acceptThread.start()

        try {
            app.repository.updateWebsiteUrl("")
            app.repository.updateVercelRelayUrl("http://127.0.0.1:$port")
            app.repository.updateLoggedInAccount("offline.sync@gmail.com", "Offline User")
            app.repository.updatePairedAccountEmail("")
            app.repository.updateCloudAccountProof("proof_token_abc.sig123")
            app.repository.updatePin("654321")

            val resolvedUrl = app.repository.resolveRecordingUploadUrl(app.repository.getSettings())
            assertEquals("http://127.0.0.1:$port/api/recordings", resolvedUrl)

            val synced = app.repository.syncAllPending()
            assertTrue("Expected queued offline recording to sync when online", synced >= 1)

            val rawHttp = capturedRequest.await()
            assertTrue(rawHttp.contains("POST /api/recordings"))
            assertTrue(rawHttp.lowercase().contains("x-droidlink-email: offline.sync@gmail.com"))
            assertTrue(rawHttp.lowercase().contains("x-droidlink-account-proof: proof_token_abc.sig123"))

            val finalEntity = app.repository.getRecordingById(insertedId)
            assertEquals(com.example.data.model.SyncStatus.SYNCED.name, finalEntity?.syncStatus)
        } finally {
            runCatching { server.close() }
            runCatching { audioFile.delete() }
            runCatching { app.repository.getRecordingById(insertedId)?.let { app.repository.deleteRecording(it) } }
        }
    }

    @Test
    fun `web consoles display offline recording queue banner, auto-record toggle, and pending queue refresh`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        listOf(
            "id=\"recOfflineQueueBanner\"",
            "id=\"recOfflineQueueList\"",
            "id=\"recAutoRecordChk\"",
            "function renderOfflineRecordingQueue(",
            "function toggleAutoRecordFromWeb(",
            "pendingRecordingsCount",
            "/api/recording/auto-toggle"
        ).forEach { token ->
            assertTrue("Local console missing offline recording queue token: $token", localHtml.contains(token))
        }

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            listOf(
                "id=\"recOfflineQueueBanner\"",
                "id=\"recOfflineQueueList\"",
                "id=\"recAutoRecordChk\"",
                "function renderOfflineRecordingQueue(",
                "function toggleAutoRecordFromCloud(",
                "pendingRecordingsCount",
                "rec_auto_toggle"
            ).forEach { token ->
                assertTrue("Vercel console missing offline recording queue token: $token", cloudHtml.contains(token))
            }
        }
    }

    @Test
    fun `audio alert mute preference persists and web consoles expose banner mute toggle and cloud screen relay`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val initial = app.repository.getSettings()
        assertFalse(initial.audioAlertsMuted)

        app.repository.setAudioAlertsMuted(true)
        assertTrue(app.repository.getSettings().audioAlertsMuted)

        app.repository.setAudioAlertsMuted(false)
        assertFalse(app.repository.getSettings().audioAlertsMuted)

        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        listOf(
            "id=\"batAudioMuteChk\"",
            "function setAudioAlertsMuted(",
            "function playLowBatteryAlertBeep()"
        ).forEach { token ->
            assertTrue("Local console missing audio mute token: $token", localHtml.contains(token))
        }

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            listOf(
                "id=\"batAudioMuteChk\"",
                "function setAudioAlertsMuted(",
                "function playLowBatteryAlertBeep()",
                "id=\"screenFallbackImg\"",
                "function fetchScreenFallbackFrame(",
                "function startScreenFallbackPoller(",
                "WebRTC NAT / ICE"
            ).forEach { token ->
                assertTrue("Vercel console missing audio mute or screen relay token: $token", cloudHtml.contains(token))
            }
        }
    }

    @Test
    fun `recording filter engine supports date, duration, and smart phone number sorting and filtering`() {
        val now = 1_760_000_000_000L
        val recTodayShort = com.example.data.model.CallRecordingEntity(
            id = 1L,
            title = "Short Client Call",
            phoneNumber = "+8801712345678",
            localPhoneNumber = "01800001111",
            filePath = "/tmp/1.m4a",
            durationMs = 25_000L,
            createdAt = now - 60_000L
        )
        val recWeekLong = com.example.data.model.CallRecordingEntity(
            id = 2L,
            title = "Long Support Call",
            phoneNumber = "+8801911223344",
            localPhoneNumber = "01800001111",
            filePath = "/tmp/2.m4a",
            durationMs = 420_000L,
            createdAt = now - 3L * 24L * 3600_000L
        )
        val recMonthMid = com.example.data.model.CallRecordingEntity(
            id = 3L,
            title = "Project Followup",
            phoneNumber = "01712-999888",
            localPhoneNumber = "",
            filePath = "/tmp/3.m4a",
            durationMs = 150_000L,
            createdAt = now - 15L * 24L * 3600_000L,
            notes = "Call 01712 later"
        )
        val recOld = com.example.data.model.CallRecordingEntity(
            id = 4L,
            title = "Old Briefing 01712345678",
            phoneNumber = "+1 (555) 234-5678",
            localPhoneNumber = "",
            filePath = "/tmp/4.m4a",
            durationMs = 90_000L,
            createdAt = now - 45L * 24L * 3600_000L
        )
        val all = listOf(recTodayShort, recWeekLong, recMonthMid, recOld)

        // Sort by date descending & ascending
        assertEquals(
            listOf(1L, 2L, 3L, 4L),
            com.example.ui.RecordingFilterEngine.filterAndSort(
                recordings = all,
                sortOrder = com.example.ui.RecordingSortOrder.DATE_DESC,
                nowMs = now
            ).map { it.id }
        )
        assertEquals(
            listOf(4L, 3L, 2L, 1L),
            com.example.ui.RecordingFilterEngine.filterAndSort(
                recordings = all,
                sortOrder = com.example.ui.RecordingSortOrder.DATE_ASC,
                nowMs = now
            ).map { it.id }
        )

        // Sort by duration descending & ascending
        assertEquals(
            listOf(2L, 3L, 4L, 1L),
            com.example.ui.RecordingFilterEngine.filterAndSort(
                recordings = all,
                sortOrder = com.example.ui.RecordingSortOrder.DURATION_DESC,
                nowMs = now
            ).map { it.id }
        )
        assertEquals(
            listOf(1L, 4L, 3L, 2L),
            com.example.ui.RecordingFilterEngine.filterAndSort(
                recordings = all,
                sortOrder = com.example.ui.RecordingSortOrder.DURATION_ASC,
                nowMs = now
            ).map { it.id }
        )

        // Date range filtering
        assertEquals(
            listOf(1L),
            com.example.ui.RecordingFilterEngine.filterAndSort(
                recordings = all,
                selectedDateFilter = com.example.ui.RecordingDateFilter.TODAY,
                nowMs = now
            ).map { it.id }
        )
        assertEquals(
            listOf(1L, 2L),
            com.example.ui.RecordingFilterEngine.filterAndSort(
                recordings = all,
                selectedDateFilter = com.example.ui.RecordingDateFilter.LAST_7_DAYS,
                nowMs = now
            ).map { it.id }
        )
        assertEquals(
            listOf(1L, 2L, 3L),
            com.example.ui.RecordingFilterEngine.filterAndSort(
                recordings = all,
                selectedDateFilter = com.example.ui.RecordingDateFilter.LAST_30_DAYS,
                nowMs = now
            ).map { it.id }
        )

        // Smart phone matching: local format 01712345678 matches +8801712345678
        val phoneOnlyMatches = com.example.ui.RecordingFilterEngine.filterAndSort(
            recordings = all,
            sortOrder = com.example.ui.RecordingSortOrder.PHONE_MATCH,
            searchQuery = "01712345678",
            phoneNumberOnly = true,
            nowMs = now
        )
        assertEquals(listOf(1L), phoneOnlyMatches.map { it.id })

        // Broad search includes title/notes, while PHONE_MATCH puts best phone hit first
        val broadPhoneRanked = com.example.ui.RecordingFilterEngine.filterAndSort(
            recordings = all,
            sortOrder = com.example.ui.RecordingSortOrder.PHONE_MATCH,
            searchQuery = "01712",
            phoneNumberOnly = false,
            nowMs = now
        )
        assertTrue(broadPhoneRanked.map { it.id }.containsAll(listOf(1L, 3L, 4L)))
        assertEquals(4L, broadPhoneRanked.last().id)
    }

    @Test
    fun `web consoles expose call recording sort order, date filter, and phone match controls`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        listOf(
            "id=\"recSortOrder\"",
            "id=\"recDateFilter\"",
            "id=\"recPhoneOnlyChk\"",
            "function getRecPhoneMatchScore(",
            "function matchesRecDateRange(",
            "function sortRecordingsList("
        ).forEach { token ->
            assertTrue("Local console missing recording filter/sort token: $token", localHtml.contains(token))
        }

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            listOf(
                "id=\"recSortOrder\"",
                "id=\"recDateFilter\"",
                "id=\"recPhoneOnlyChk\"",
                "function getRecPhoneMatchScore(",
                "function matchesRecDateRange(",
                "function sortRecordingsList("
            ).forEach { token ->
                assertTrue("Vercel console missing recording filter/sort token: $token", cloudHtml.contains(token))
            }
        }
    }

    @Test
    fun `web consoles arrange compact programs at top for mobile devices`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val tokens = listOf(
            "id=\"mobileProgramsDock\"",
            "class=\"mobile-programs-grid\"",
            "class=\"mobile-prog-tile",
            ".hero-showcase { min-height: 82px;",
            ".program-gallery { grid-template-columns: repeat(3, minmax(0, 1fr));",
            "main > .card[id$=\"Banner\"]"
        )
        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        tokens.forEach { token ->
            assertTrue("Local console missing mobile compact program token: $token", localHtml.contains(token))
        }

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            tokens.forEach { token ->
                assertTrue("Vercel console missing mobile compact program token: $token", cloudHtml.contains(token))
            }
        }
    }

    @Test
    fun `notification helper supports stealth mode and respects disabled notifications`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        NotificationHelper.ensureChannel(app)

        // When in-app notifications are hidden, buildSessionNotification/minimal use SILENT_BG_CHANNEL_ID & stealth copy
        NotificationHelper.setNotificationsHiddenSync(app, true)
        assertTrue(NotificationHelper.isNotificationsHidden(app))
        assertFalse(NotificationHelper.canShowInteractiveNotifications(app))

        val sessionNotif = NotificationHelper.buildSessionNotification(
            context = app,
            title = "DroidLink Remote Camera",
            text = "Streaming",
            stopIntent = Intent(app, WebPortalService::class.java),
            requestCode = 9001
        )
        assertEquals(NotificationHelper.SILENT_BG_CHANNEL_ID, sessionNotif.channelId)
        assertEquals(android.app.Notification.VISIBILITY_SECRET, sessionNotif.visibility)

        val fallbackNotif = NotificationHelper.buildMinimalFallbackNotification(app)
        assertEquals(NotificationHelper.SILENT_BG_CHANNEL_ID, fallbackNotif.channelId)
        assertEquals(android.app.Notification.VISIBILITY_SECRET, fallbackNotif.visibility)

        // Restore visible mode, then revoke POST_NOTIFICATIONS at OS level
        NotificationHelper.setNotificationsHiddenSync(app, false)
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(NotificationHelper.isSystemNotificationsEnabled(app))
        assertTrue(NotificationHelper.canShowInteractiveNotifications(app))

        Shadows.shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(NotificationHelper.isSystemNotificationsEnabled(app))
        assertFalse(NotificationHelper.canShowInteractiveNotifications(app))
    }

    @Test
    fun `web portal keeps keepalive alarm and boot receiver running when notifications are off`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        NotificationHelper.setNotificationsHiddenSync(app, true)
        ServiceStateBus.setKeepAlwaysOnCached(true)
        runBlocking {
            app.repository.setHideMobileNotifications(true)
            app.repository.updateKeepAlwaysOn(true)
            app.repository.updateLoggedInAccount("keepalive@gmail.com", "Keep Alive")
        }

        val controller = Robolectric.buildService(WebPortalService::class.java).create()
        val service = controller.get()
        service.onStartCommand(
            Intent(app, WebPortalService::class.java).setAction(WebPortalService.ACTION_START),
            0,
            1
        )
        assertTrue(WebPortalService.isServiceActive)

        service.onTaskRemoved(Intent(app, WebPortalService::class.java))
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarm = Shadows.shadowOf(alarmManager)
        assertNotNull("Expected keepalive alarm even with notifications hidden", shadowAlarm.nextScheduledAlarm)

        val bootReceiver = com.example.service.BootCompletedReceiver()
        bootReceiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        service.onStartCommand(
            Intent(app, WebPortalService::class.java).setAction(WebPortalService.ACTION_STOP),
            0,
            2
        )
        controller.destroy()
        NotificationHelper.setNotificationsHiddenSync(app, false)
    }

    @Test
    fun `viewmodel marks permissions ready even when post notifications is denied`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        runBlocking {
            app.repository.setPermissionsGrantedOnce(false)
            app.repository.setHideMobileNotifications(false)
        }
        Shadows.shadowOf(app).grantPermissions(
            android.Manifest.permission.CAMERA,
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.READ_PHONE_STATE,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        )
        Shadows.shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

        val vm = DroidLinkViewModel(app)
        vm.setHideMobileNotifications(true)
        vm.refreshPermissions()

        val mainShadow = Shadows.shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + 8_000L
        while (System.currentTimeMillis() < deadline) {
            mainShadow.idle()
            val s = runBlocking { app.repository.getSettings() }
            if (s.hideMobileNotifications && s.permissionsGrantedOnce) break
            Thread.sleep(25L)
        }

        val finalSettings = runBlocking { app.repository.getSettings() }
        assertTrue(finalSettings.hideMobileNotifications)
        assertTrue(
            "Core permissions should be considered granted even with POST_NOTIFICATIONS denied",
            finalSettings.permissionsGrantedOnce
        )
        assertFalse(vm.permissions.value.notifications)

        NotificationHelper.setNotificationsHiddenSync(app, false)
    }

    @Test
    fun `webrtc capability helper builds custom TURN specs, deduplicates servers, and classifies ICE paths`() {
        val custom = WebRtcCapabilityHelper.buildCustomTurnSpecs(
            urlsRaw = "turn:relay.example.com:3478, turns:relay.example.com:443?transport=tcp, relay2.example.com:5349",
            username = "alice",
            credential = "pw123"
        )
        assertEquals(3, custom.size)
        assertTrue(custom.all { it.username == "alice" && it.credential == "pw123" })
        assertTrue(custom.last().urls.first().startsWith("turn:"))
        assertTrue(WebRtcCapabilityHelper.hasTurnInSpecs(custom))

        val external = WebRtcCapabilityHelper.parseIceServerSpecsJson(
            JSONArray(
                """
                [
                  {"urls": ["stun:stun.l.google.com:19302", "stun:stun.cloudflare.com:3478"]},
                  {"urls": "turn:relay.example.com:3478", "username": "alice", "credential": "pw123"}
                ]
                """.trimIndent()
            )
        )
        val merged = WebRtcCapabilityHelper.mergeIceServerSpecs(custom = custom, external = external)
        // Duplicate turn:relay.example.com:3478 with same user/cred should be deduplicated
        val relayCount = merged.count { it.urls.contains("turn:relay.example.com:3478") }
        assertEquals(1, relayCount)
        assertTrue(WebRtcCapabilityHelper.hasTurnInSpecs(merged))

        assertEquals("TURN Relay", WebRtcCapabilityHelper.classifyIceCandidatePath("candidate:1 1 udp 16777215 1.2.3.4 5555 typ relay raddr 0.0.0.0 rport 0"))
        assertEquals("STUN NAT", WebRtcCapabilityHelper.classifyIceCandidatePath("candidate:2 1 udp 1686052607 203.0.113.5 41234 typ srflx raddr 192.168.1.10 rport 41234"))
        assertEquals("Direct P2P", WebRtcCapabilityHelper.classifyIceCandidatePath("candidate:3 1 udp 2122260223 192.168.1.10 41234 typ host"))
        assertNull(WebRtcCapabilityHelper.classifyIceCandidatePath(""))
    }

    @Test
    fun `service state bus and viewmodel persist custom TURN config and WebRTC ICE diagnostics`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        ServiceStateBus.updateWebRtcDiagnostics(icePath = "TURN Relay", hasTurn = true)
        assertEquals("TURN Relay", ServiceStateBus.state.value.webrtcIcePath)
        assertTrue(ServiceStateBus.state.value.webrtcHasTurn)

        val vm = DroidLinkViewModel(app)
        vm.saveTurnConfig(
            urls = "turns:global.relay.metered.ca:443?transport=tcp",
            username = "u_turn",
            credential = "p_turn",
            forceRelay = true
        )
        val mainShadow = Shadows.shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + 6_000L
        while (System.currentTimeMillis() < deadline) {
            mainShadow.idle()
            val s = runBlocking { app.repository.getSettings() }
            if (s.forceTurnRelay && s.customTurnUrls == "turns:global.relay.metered.ca:443?transport=tcp") break
            Thread.sleep(20L)
        }
        val saved = runBlocking { app.repository.getSettings() }
        assertEquals("turns:global.relay.metered.ca:443?transport=tcp", saved.customTurnUrls)
        assertEquals("u_turn", saved.customTurnUsername)
        assertEquals("p_turn", saved.customTurnCredential)
        assertTrue(saved.forceTurnRelay)
    }

    @Test
    fun `web consoles expose cross-network TURN config and ICE candidate batching`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        listOf(
            "latestLocalIceServers",
            "function waitForInitialIceWarmup(",
            "function flushLocalIceBatch(",
            "function detectPeerIcePath(",
            "function isLocalPeerNegotiating(",
            "function onWebRtcPillClick(",
            "lastPongAt",
            "WebRTC: Connecting...",
            "pc.oniceconnectionstatechange"
        ).forEach { token ->
            assertTrue("Local console missing cross-network WebRTC token: $token", localHtml.contains(token))
        }

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public"))
            .firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            listOf(
                "id=\"turnConfigCard\"",
                "id=\"turnUrlsInput\"",
                "id=\"forceTurnRelayChk\"",
                "function saveCloudTurnConfig(",
                "function waitForInitialIceWarmup(",
                "function flushLocalIceBatch(",
                "webrtc_ice_batch",
                "webrtc_error",
                "entry.offerId",
                "function isControlP2pAlive(",
                "Host Online (P2P)",
                "lastPongAt",
                "WebRTC: Connecting...",
                "WebRTC: Needs TURN",
                "function onWebRtcPillClick(",
                "pc.oniceconnectionstatechange",
                "function detectPeerIcePath(",
                "manualDeviceSelection",
                "isCloudPeerNegotiating",
                "KV_REST_API_URL"
            ).forEach { token ->
                assertTrue("Vercel console missing cross-network WebRTC token: $token", cloudHtml.contains(token))
            }
        }
    }

    @Test
    fun `saveWebsiteConfig infers vercelRelayUrl from public URL and skips blocking IP lookup in background telemetry`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        runBlocking {
            app.repository.updateVercelRelayUrl("")
            app.repository.updateWebsiteUrl("")
        }
        val vm = DroidLinkViewModel(app)
        val mainShadow = Shadows.shadowOf(Looper.getMainLooper())

        vm.saveWebsiteConfig(
            url = "https://droidlink-test.vercel.app/api/recordings",
            portText = "8080",
            pinText = "482910",
            vercelUrl = ""
        )
        val deadline = System.currentTimeMillis() + 6_000L
        while (System.currentTimeMillis() < deadline) {
            mainShadow.idle()
            val s = runBlocking { app.repository.getSettings() }
            if (s.vercelRelayUrl == "https://droidlink-test.vercel.app" &&
                s.websiteUploadUrl == "https://droidlink-test.vercel.app/api/recordings"
            ) {
                break
            }
            Thread.sleep(20L)
        }
        mainShadow.idle()
        val saved = runBlocking { app.repository.getSettings() }
        assertEquals("https://droidlink-test.vercel.app", saved.vercelRelayUrl)
        assertEquals("https://droidlink-test.vercel.app/api/recordings", saved.websiteUploadUrl)

        val startMs = System.currentTimeMillis()
        com.example.service.DeviceTelemetryHelper.refreshDeviceTelemetry(
            context = app,
            forcePublicIpLookup = false,
            allowBlockingNetworkLookup = false
        )
        val elapsedMs = System.currentTimeMillis() - startMs
        assertTrue("Non-blocking telemetry refresh took too long: ${elapsedMs}ms", elapsedMs < 2_000L)
        com.example.service.WebPortalService.stop(app)
        mainShadow.idle()
    }

    @Test
    fun `call recordings exact date and dedicated phone number filters work across engine and web consoles`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val cal1 = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 10, 14, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val cal2 = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 15, 9, 15, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val r1 = com.example.data.model.CallRecordingEntity(
            id = 101L,
            title = "Call A",
            phoneNumber = "+8801711223344",
            callMode = com.example.data.model.CallMode.OFFLINE_GSM.name,
            filePath = "/tmp/a.m4a",
            fileSizeBytes = 1000L,
            durationMs = 90_000L,
            createdAt = cal1.timeInMillis,
            syncStatus = com.example.data.model.SyncStatus.SYNCED.name
        )
        val r2 = com.example.data.model.CallRecordingEntity(
            id = 102L,
            title = "Call B",
            phoneNumber = "+8801855667788",
            callMode = com.example.data.model.CallMode.OFFLINE_GSM.name,
            filePath = "/tmp/b.m4a",
            fileSizeBytes = 1000L,
            durationMs = 45_000L,
            createdAt = cal2.timeInMillis,
            syncStatus = com.example.data.model.SyncStatus.SYNCED.name
        )
        val r3 = com.example.data.model.CallRecordingEntity(
            id = 103L,
            title = "Call C",
            phoneNumber = "01711223344",
            callMode = com.example.data.model.CallMode.ONLINE_VOIP.name,
            filePath = "/tmp/c.m4a",
            fileSizeBytes = 1000L,
            durationMs = 120_000L,
            createdAt = cal2.timeInMillis + 60_000L,
            syncStatus = com.example.data.model.SyncStatus.PENDING.name
        )
        val list = listOf(r1, r2, r3)

        val byExactDate = com.example.ui.RecordingFilterEngine.filterAndSort(
            recordings = list,
            specificDateIso = "2026-12-15"
        )
        assertEquals(listOf(103L, 102L), byExactDate.map { it.id })

        val byPhone = com.example.ui.RecordingFilterEngine.filterAndSort(
            recordings = list,
            phoneNumberFilter = "01711223344",
            sortOrder = com.example.ui.RecordingSortOrder.PHONE_MATCH
        )
        assertEquals(listOf(103L, 101L), byPhone.map { it.id })

        val byDateAndPhone = com.example.ui.RecordingFilterEngine.filterAndSort(
            recordings = list,
            specificDateIso = "2026-12-15",
            phoneNumberFilter = "01711"
        )
        assertEquals(listOf(103L), byDateAndPhone.map { it.id })

        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        listOf("id=\"recPhoneFilter\"", "id=\"recSpecificDate\"", "matchesRecSpecificDate").forEach { token ->
            assertTrue("Local web console missing filter token: $token", localHtml.contains(token))
        }
        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public")).firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            listOf("id=\"recPhoneFilter\"", "id=\"recSpecificDate\"", "matchesRecSpecificDate").forEach { token ->
                assertTrue("Vercel web console missing filter token: $token", cloudHtml.contains(token))
            }
        }
    }

    @Test
    fun `permission profile latches granted permissions and computes post-reinstall restore plan`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        app.getSharedPreferences(com.example.service.PermissionProfileStore.PREFS_FILE_NAME, android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        app.getSharedPreferences("droidlink_perm_asked", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()

        val initialSnap = com.example.ui.PermissionSnapshot(
            camera = true,
            microphone = true,
            phoneState = true,
            location = false,
            notifications = true,
            accessibility = true,
            batteryUnrestricted = true,
            autoRevokeExempt = true
        )
        val saved = com.example.service.PermissionProfileStore.recordGranted(app, initialSnap, sdkInt = 34)
        assertTrue(saved.hadAnyGranted)
        assertTrue(saved.camera)
        assertTrue(saved.microphone)
        assertTrue(saved.phoneState)
        assertFalse(saved.location)
        assertTrue(saved.notifications)
        assertTrue(saved.accessibility)
        assertTrue(saved.batteryUnrestricted)
        assertTrue(saved.autoRevokeExempt)

        // Simulate reinstall: all OS permissions are reset to false, profile remains restored
        val resetSnap = com.example.ui.PermissionSnapshot(
            camera = false,
            microphone = false,
            phoneState = false,
            location = false,
            notifications = false,
            accessibility = false,
            batteryUnrestricted = false,
            autoRevokeExempt = false
        )
        val afterReset = com.example.service.PermissionProfileStore.recordGranted(app, resetSnap, sdkInt = 34)
        assertTrue(afterReset.camera)
        assertTrue(afterReset.accessibility)
        assertTrue(afterReset.batteryUnrestricted)

        val planVisibleNotif = com.example.service.PermissionProfileStore.computeRestorePlan(
            profile = afterReset,
            current = resetSnap,
            hideMobileNotifications = false,
            sdkInt = 34
        )
        assertTrue(planVisibleNotif.hasPendingRestore)
        assertTrue(planVisibleNotif.missingRuntimePermissions.contains(android.Manifest.permission.CAMERA))
        assertTrue(planVisibleNotif.missingRuntimePermissions.contains(android.Manifest.permission.RECORD_AUDIO))
        assertTrue(planVisibleNotif.missingRuntimePermissions.contains(android.Manifest.permission.READ_PHONE_STATE))
        assertTrue(planVisibleNotif.missingRuntimePermissions.contains(android.Manifest.permission.POST_NOTIFICATIONS))
        assertFalse(planVisibleNotif.missingRuntimePermissions.contains(android.Manifest.permission.ACCESS_FINE_LOCATION))
        assertTrue(planVisibleNotif.needsBatteryUnrestricted)
        assertTrue(planVisibleNotif.needsAutoRevokeExempt)
        assertTrue(planVisibleNotif.needsAccessibility)

        val planHiddenNotif = com.example.service.PermissionProfileStore.computeRestorePlan(
            profile = afterReset,
            current = resetSnap,
            hideMobileNotifications = true,
            sdkInt = 34
        )
        assertFalse(planHiddenNotif.missingRuntimePermissions.contains(android.Manifest.permission.POST_NOTIFICATIONS))

        assertFalse(com.example.service.PermissionProfileStore.hasAutoPromptedThisInstall(app))
        com.example.service.PermissionProfileStore.markAutoPromptedThisInstall(app)
        assertTrue(com.example.service.PermissionProfileStore.hasAutoPromptedThisInstall(app))

        val resXmlDir = listOf(File("app/src/main/res/xml"), File("src/main/res/xml")).firstOrNull { it.exists() }
        if (resXmlDir != null) {
            val backupRules = File(resXmlDir, "backup_rules.xml").readText()
            val dataRules = File(resXmlDir, "data_extraction_rules.xml").readText()
            assertTrue(backupRules.contains("droidlink_permission_profile.xml"))
            assertTrue(dataRules.contains("droidlink_permission_profile.xml"))
        }
    }

    @Test
    fun `shizuku status, user service validation, manifest provider, and web telemetry work safely`() {
        val notInstalled = com.example.shizuku.ShizukuStatus()
        assertEquals("Not Installed", notInstalled.modeLabel)
        assertFalse(notInstalled.isPrivilegedActive)

        val notRunning = com.example.shizuku.ShizukuStatus(installed = true)
        assertEquals("Not Running", notRunning.modeLabel)

        val permNeeded = com.example.shizuku.ShizukuStatus(installed = true, running = true)
        assertEquals("Permission Needed", permNeeded.modeLabel)

        val ready = com.example.shizuku.ShizukuStatus(
            installed = true,
            running = true,
            granted = true,
            serviceBound = true,
            uid = 2000,
            version = 13
        )
        assertEquals("ADB Shell (UID 2000)", ready.modeLabel)
        assertTrue(ready.isPrivilegedActive)

        val root = ready.copy(uid = 0)
        assertEquals("Root (UID 0)", root.modeLabel)

        val svc = com.example.shizuku.ShizukuUserService()
        assertTrue(svc.applyKeepAliveBoost("com.evil;rm -rf /").startsWith("ERROR:"))
        assertTrue(
            svc.applyMaxPerformanceAndPermissions("bad pkg!", "bad/comp")
                .startsWith("ERROR:")
        )
        assertFalse(svc.injectKeyEvent(99999))

        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        val manifestFile = listOf(File("app/src/main/AndroidManifest.xml"), File("src/main/AndroidManifest.xml"))
            .firstOrNull { it.exists() }
        if (manifestFile != null) {
            val manifest = manifestFile.readText()
            assertTrue(manifest.contains("rikka.shizuku.ShizukuProvider"))
            assertTrue(manifest.contains("moe.shizuku.privileged.api"))
        }

        val localHtml = app.assets.open("web_console.html").bufferedReader().use { it.readText() }
        assertTrue(localHtml.contains("Shizuku Engine"))
        assertTrue(localHtml.contains("id=\"shizukuBoostBtn\""))
        assertTrue(localHtml.contains("id=\"shizukuGrantAllBtn\""))
        assertTrue(localHtml.contains("Shizuku Relay"))
        assertTrue(localHtml.contains("/api/shizuku/boost"))
        assertTrue(localHtml.contains("/api/shizuku/grant-all"))

        val vercelRoot = listOf(File("vercel-web/public"), File("../vercel-web/public")).firstOrNull { it.exists() }
        if (vercelRoot != null) {
            val cloudHtml = File(vercelRoot, "index.html").readText()
            assertTrue(cloudHtml.contains("Shizuku Engine"))
            assertTrue(cloudHtml.contains("id=\"shizukuBoostBtn\""))
            assertTrue(cloudHtml.contains("id=\"shizukuGrantAllBtn\""))
            assertTrue(cloudHtml.contains("Shizuku Relay"))
            assertTrue(cloudHtml.contains("shizuku_screen_keepalive"))
        }

        // Verify silent Shizuku auto-grant per-install guard
        app.getSharedPreferences("droidlink_perm_asked", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        assertFalse(com.example.service.PermissionProfileStore.hasShizukuAutoGrantedThisInstall(app))
        com.example.service.PermissionProfileStore.markShizukuAutoGrantedThisInstall(app)
        assertTrue(com.example.service.PermissionProfileStore.hasShizukuAutoGrantedThisInstall(app))

        // Verify heartbeat backoff policy
        assertEquals(
            450L,
            com.example.data.remote.VercelRelayClient.computeNextHeartbeatDelayMs(
                negotiating = true,
                hadActivity = false,
                mediaOrControlActive = false,
                ecoThrottle = false,
                consecutiveFailures = 3
            )
        )
        assertEquals(
            2000L,
            com.example.data.remote.VercelRelayClient.computeNextHeartbeatDelayMs(
                negotiating = false,
                hadActivity = false,
                mediaOrControlActive = false,
                ecoThrottle = false,
                consecutiveFailures = 1
            )
        )
        assertEquals(
            4000L,
            com.example.data.remote.VercelRelayClient.computeNextHeartbeatDelayMs(
                negotiating = false,
                hadActivity = false,
                mediaOrControlActive = false,
                ecoThrottle = false,
                consecutiveFailures = 2
            )
        )
        assertEquals(
            8000L,
            com.example.data.remote.VercelRelayClient.computeNextHeartbeatDelayMs(
                negotiating = false,
                hadActivity = false,
                mediaOrControlActive = false,
                ecoThrottle = false,
                consecutiveFailures = 5
            )
        )
    }

    @Test
    fun `shizuku text sanitizer and wireless debugging intent behave safely`() {
        val app = ApplicationProvider.getApplicationContext<DroidLinkApp>()
        assertEquals("Hello World 123", com.example.shizuku.ShizukuManager.sanitizePrintableAscii("  Hello World 123  "))
        assertNull(com.example.shizuku.ShizukuManager.sanitizePrintableAscii(""))
        assertNull(com.example.shizuku.ShizukuManager.sanitizePrintableAscii("line1\nline2"))
        assertNull(com.example.shizuku.ShizukuManager.sanitizePrintableAscii("বাংলা"))
        assertNull(com.example.shizuku.ShizukuManager.sanitizePrintableAscii("a".repeat(241)))

        val intent = NotificationHelper.buildWirelessDebuggingIntent(app)
        assertTrue(
            intent.action == android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS ||
                intent.action == android.provider.Settings.ACTION_SETTINGS
        )
        assertFalse(com.example.shizuku.ShizukuManager.wasPreviouslyActive(app))
    }
}

