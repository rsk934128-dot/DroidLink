package com.example.ui

import androidx.compose.runtime.Immutable

@Immutable
interface LocalizedText {
    val appTitle: String
    val navConsole: String
    val navRecordings: String
    val navPortal: String
    val navSettings: String
    val heroSubtitle: String
    val webPortalTitle: String
    val webPortalRunning: String
    val webPortalStopped: String
    val startPortal: String
    val stopPortal: String
    val copyUrl: String
    val pairingPin: String
    val callRecorderTitle: String
    val callRecorderDesc: String
    val startOfflineCallRec: String
    val startOnlineCallRec: String
    val stopRecording: String
    val autoRecordGsm: String
    val autoUploadDesc: String
    val remoteCameraTitle: String
    val remoteCameraDesc: String
    val startCamera: String
    val stopCamera: String
    val switchLens: String
    val toggleFlash: String
    val screenMonitorTitle: String
    val screenMonitorDesc: String
    val startScreenMonitor: String
    val stopScreenMonitor: String
    val remoteControlTitle: String
    val remoteControlReady: String
    val remoteControlNeedsSetup: String
    val openAccessibilitySettings: String
    val stopAllSessions: String
    val recordingsTitle: String
    val syncAllWebsite: String
    val noRecordingsYet: String
    val noRecordingsTip: String
    val portalInstructionsTitle: String
    val portalInstructionsBody: String
    val liveCameraPreview: String
    val liveScreenPreview: String
    val settingsTitle: String
    val websiteEndpointLabel: String
    val websiteEndpointHint: String
    val testConnection: String
    val saveSettings: String
    val portalPortLabel: String
    val requirePinLabel: String
    val permissionsTitle: String
    val grantPermission: String
    val granted: String
    val missing: String
    val onlineBadge: String
    val offlineBadge: String
    val languageLabel: String
    val alwaysOnHostLabel: String
    val alwaysOnHostDesc: String
    val batterySettingsLabel: String
    val openWebsiteLabel: String
    val hostChecklistTitle: String
    val scanQrTitle: String
    val scanQrBtn: String
    val scanQrGuide: String
    val manualPairTitle: String
    val connectAccountBtn: String
    val pairedAccountLabel: String
    val vercelUrlLabel: String
    val vercelUrlHint: String
    val vercelLiveBadge: String
    val webrtcStandbyLabel: String
    val webrtcStandbyBadge: String
    val remoteMicTitle: String
    val remoteMicDesc: String
    val startMicExchange: String
    val stopMicExchange: String
    val muteMicLabel: String
    val unmuteMicLabel: String
    val speakerOnLabel: String
    val speakerOffLabel: String
    val deviceNameLabel: String
    val deviceIdLabel: String
    val multiDeviceReadyHint: String
    val restrictedGuideTitle: String
    val restrictedGuideSteps: String
    val openAppInfoRestrictedBtn: String
    val openAccessibilityStepBtn: String
    val restrictedHowToBtn: String
    val firebaseCloudTitle: String
    val firebaseSignedInAs: String
    val firebaseSignOutBtn: String
    val cloudFleetTitle: String
    val cloudSyncActive: String
    val cloudSyncLoading: String
    val cloudRemoveDeviceDesc: String
    val cloudRecordingsCountLabel: String
    val permissionsHubSubtitle: String
    val websiteControlledTitle: String
    val websiteControlledSubtitle: String
    val grantAllPermissionsBtn: String
    val openQrCameraBtn: String
    val hideQrCameraBtn: String
    val permCameraLabel: String
    val permMicLabel: String
    val permPhoneLabel: String
    val permNotifLabel: String
    val permAccessLabel: String
    val permBatteryLabel: String
    val programReadyLabel: String
    val programActiveWebLabel: String
    val firebaseLinkGoogleBtn: String
    val localAccountCloudHint: String
    val permPersistTip: String
    val openAppPermissionsBtn: String
    val permRestoreTitle: String
    val permRestoreSubtitle: String
    val permRestoreOsNote: String
    val permRestoreStartBtn: String
    val permRestoreLaterBtn: String
    val permRestoreDoneMsg: String
    val permRestoreStepBattery: String
    val permRestoreStepAutoRevoke: String
    val permRestoreStepAccessibility: String
    val permRestoreMissingPrefix: String
    val shizukuTitle: String
    val shizukuSubtitle: String
    val shizukuActiveBadge: String
    val shizukuPermNeededBadge: String
    val shizukuNotRunningBadge: String
    val shizukuNotInstalledBadge: String
    val shizukuInstallBtn: String
    val shizukuOpenBtn: String
    val shizukuGrantBtn: String
    val shizukuAutoSetupBtn: String
    val shizukuBoostBtn: String
    val shizukuBoostDoneMsg: String
    val shizukuAutoSetupDoneMsg: String
    val shizukuSilentRestoreMsg: String
    val shizukuWirelessDebugBtn: String
    val navAdmin: String
    val adminPanelTitle: String
    val adminPanelSubtitle: String
    val adminProtectionTitle: String
    val adminProtectionActiveDesc: String
    val adminProtectionInactiveDesc: String
    val activateDeviceAdminBtn: String
    val manageDeviceAdminBtn: String
    val lockDeviceNowBtn: String
    val enterpriseOwnerTitle: String
    val enterpriseOwnerReadyDesc: String
    val enterpriseOwnerNeedSetupDesc: String
    val enterpriseUninstallLockLabel: String
    val enterpriseFactoryResetLockLabel: String
    val enterpriseAdbTitle: String
    val enterpriseOsHonestNote: String
    val copyCommandBtn: String
    val hostManageTitle: String
    val restartHostBtn: String
    val syncRecordingsNowBtn: String
    val adminPinTitle: String
    val adminPinDesc: String
    val adminPinPlaceholder: String
    val saveAdminPinBtn: String
    val removeAdminPinBtn: String
    val adminPinGateTitle: String
    val adminPinGateSubtitle: String
    val adminUnlockBtn: String
    val adminPinWrongMsg: String
    val adminAuditTitle: String
    val clearAuditBtn: String
    val noAuditLogsYet: String
    val statusProtectedLabel: String
    val statusUnprotectedLabel: String
    val statusOwnerLabel: String
    val statusStandardLabel: String
    val emiAntiBypassLabel: String
    val emiAntiBypassDesc: String
    val lockScreenNoticeLabel: String
    val lockScreenNoticeHint: String
    val applyLockNoticeBtn: String
    val enterpriseQrTitle: String
    val enterpriseQrDesc: String
    val apkDownloadUrlLabel: String
    val generateEnterpriseQrBtn: String
    val copyQrJsonBtn: String
    val emiZeroTouchExplain: String
    val navMap: String
    val permLocationLabel: String
    val networkMapTitle: String
    val networkMapSubtitle: String
    val deviceLocationIpTitle: String
    val refreshTelemetryBtn: String
    val openGoogleMapsBtn: String
    val grantLocationBtn: String
    val ipSearchCardTitle: String
    val ipSearchHint: String
    val searchIpBtn: String
    val usePhonePublicIpBtn: String
    val simSearchCardTitle: String
    val simSearchHint: String
    val searchSimBtn: String
    val activeSimsCardTitle: String
    val emiKioskTitle: String
    val emiKioskSubtitle: String
    val emiAutoLockSwitchLabel: String
    val emiCustomerNameLabel: String
    val emiImeiLabel: String
    val emiDetectImeiBtn: String
    val emiDueDateLabel: String
    val emiDueAmountLabel: String
    val emiPaymentInfoLabel: String
    val emiSupportPhoneLabel: String
    val emiSaveConfigBtn: String
    val emiLockKioskNowBtn: String
    val emiMarkPaidUnlockBtn: String
    val geofenceCardTitle: String
    val geofenceCardSub: String
    val geofenceEnableSwitch: String
    val geofenceZoneNameLbl: String
    val geofenceLatLbl: String
    val geofenceLonLbl: String
    val geofenceRadiusLbl: String
    val geofenceUsePhoneGpsBtn: String
    val geofenceSaveBtn: String
    val geofenceClearAlertsBtn: String
    val geofenceInsideBadge: String
    val geofenceBreachBadge: String
    val geofenceAlertsTitle: String
    val gpsTrailPointsLbl: String
    val antiTheftSimSirenTitle: String
    val antiTheftSimSirenSub: String
    val simWatchSwitchLabel: String
    val trustedSimLabel: String
    val currentSimLabel: String
    val trustCurrentSimBtn: String
    val clearSimAlertsBtn: String
    val startSirenBtn: String
    val stopSirenBtn: String
    val sirenRingingBadge: String
    val simSwapAlertBadge: String
    val sirenActiveBannerText: String
    val noSimAlertsYet: String
    val hideNotificationsLabel: String
    val hideNotificationsDesc: String
    val hiddenBadge: String
    val accessibilityRebindHint: String
    val samsungAutoBlockerNote: String
    val openSecuritySettingsBtn: String
    val testAccessibilityBtn: String
    val permScreenStandbyLabel: String
    val allowOnceBtn: String
    val armedReadyBadge: String
    val permNotifHiddenGranted: String
    val colorOsRestrictedGuide: String
    val openDeveloperOptionsBtn: String
    val restrictedLockedBadge: String
    val restrictedUnlockedBadge: String
    val autoRevokeFixBtn: String
    val backgroundMediaArmedLabel: String
    val permFileManagerLabel: String
    val permFileManagerGrantBtn: String
    val permFileManagerAddMoreBtn: String
    val permFileManagerSelectFilesBtn: String
    val permFileManagerOpenBtn: String
    val permFileManagerGuide: String
    val recSearchPlaceholder: String
    val recClearFiltersBtn: String
    val recAddTagBtn: String
    val recTagInputHint: String
    val recNoMatchSearch: String
    val recOtherNumberLabel: String
    val recDeviceSimLabel: String
    val recUnknownNumber: String
    val recSavedMapBtn: String
    val recMapDialogTitle: String
    val recCopyCoordsBtn: String
    val recNoGpsSaved: String
    val themeModeLabel: String
    val themeDarkLabel: String
    val themeLightLabel: String
    val toggleThemeDesc: String
    val signalStrengthDesc: String
    val signalDialogTitle: String
    val signalStandbyLabel: String
    val signalMeasuringLabel: String
    val signalExcellentLabel: String
    val signalGoodLabel: String
    val signalFairLabel: String
    val signalPoorLabel: String
    val exportCsvBtn: String
    val exportCsvEmptyMsg: String
    val exportCsvSuccessMsg: String
    val exportCsvFailMsg: String
    val showGpsTrailLbl: String
    val gpsTrailPreviewTitle: String
    val gpsTrailEmptyHint: String
    val lowBatAlertTitle: String
    val lowBatAlertSub: String
    val lowBatAlertEnableLbl: String
    val lowBatThresholdLbl: String
    val lowBatBannerTitle: String
    val lowBatBannerDismiss: String
    val lowBatSettingsBtn: String
    val lowBatMuteAlertsLbl: String
    val lowBatAlertsMutedLbl: String
    val batteryOptCardTitle: String
    val batteryOptCardSub: String
    val batteryOptUnrestrictedBadge: String
    val batteryOptRestrictedBadge: String
    val batteryOptPowerSaveOnBadge: String
    val batteryOptEcoSwitchTitle: String
    val batteryOptEcoSwitchDesc: String
    val batteryOptListBtn: String
    val batteryOptAppUsageBtn: String
    val batteryOptTip: String
    val remoteControlToggleLabel: String
    val remoteControlToggleDesc: String
    val remoteControlOnBadge: String
    val remoteControlOffBadge: String
    val openAccessibilityOnOffBtn: String
    val recNotesTitle: String
    val recNotesAddBtn: String
    val recNotesEditBtn: String
    val recNotesSaveBtn: String
    val recNotesCancelBtn: String
    val recNotesClearBtn: String
    val recNotesPlaceholder: String
    val recNotesEmptyHint: String
    val recNotesSavedBadge: String
    val portalWifiVsCloudHint: String
    val qrScreenTitle: String
    val qrPickPhotoBtn: String
    val qrFlashBtn: String
    val qrSwitchCameraBtn: String
    val qrOpenLinkBtn: String
    val qrScanAgainBtn: String
    val qrUseAsServerBtn: String
    val qrSearchWebBtn: String
    val qrDetectedLinkTitle: String
    val qrNoBrowserMsg: String
    val qrNoCodeInPhotoMsg: String
    val qrCameraReadyHint: String
    val qrCameraPermissionPrompt: String
    val qrCameraRetryBtn: String
    val recNotesModalTitle: String
    val recNotesOpenModalBtn: String
    val recNotesPreviewBtn: String
    val recNotesWriteBtn: String
    val recNotesTemplateBtn: String
    val recNotesQuickKeyPoints: String
    val recNotesQuickDecisions: String
    val recNotesQuickActionItem: String
    val recNotesQuickFollowUp: String
    val recNotesCopyBtn: String
    val openRecordingsBtn: String
    val recSortLabel: String
    val recSortNewest: String
    val recSortOldest: String
    val recSortLongest: String
    val recSortShortest: String
    val recSortPhoneMatch: String
    val recDateLabel: String
    val recDateAll: String
    val recDateToday: String
    val recDate7Days: String
    val recDate30Days: String
    val recPhoneOnlyChip: String
    val recPhoneFilterPlaceholder: String
    val recSpecificDatePlaceholder: String
    val recClearDateBtn: String
    val recClearPhoneBtn: String
    val recAdvancedFiltersBtn: String
    val permNotifOffActiveNote: String
    val openOsNotifSettingsBtn: String
    val notifOffAlwaysOnBanner: String
    val turnConfigTitle: String
    val turnConfigSub: String
    val turnUrlsLabel: String
    val turnUrlsHint: String
    val turnUsernameLabel: String
    val turnCredentialLabel: String
    val forceTurnRelayLabel: String
    val forceTurnRelayDesc: String
    val saveTurnConfigBtn: String
    val reconnectWebRtcBtn: String
    val turnActiveBadge: String
    val turnStunOnlyBadge: String
    val icePathLabel: String
}

object AppStrings {
    val bengali: LocalizedText = object : LocalizedText {
        override val appTitle = "ড্রয়েডলিংক"
        override val navConsole = "পারমিশন"
        override val navRecordings = "কল রেকর্ড"
        override val navPortal = "ওয়েব পোর্টাল"
        override val navSettings = "সেটিংস"
        override val heroSubtitle = "শুধু পারমিশন ও হোস্ট ব্রিজ — ক্যামেরা, স্ক্রিন ও সব প্রোগ্রাম ওয়েবসাইট থেকে রিমোট হবে"
        override val webPortalTitle = "ওয়েব কন্ট্রোল পোর্টাল"
        override val webPortalRunning = "ওয়েবসাইট পোর্টাল চালু আছে"
        override val webPortalStopped = "পোর্টাল বন্ধ আছে"
        override val startPortal = "পোর্টাল চালু করুন"
        override val stopPortal = "বন্ধ করুন"
        override val copyUrl = "লিংক কপি"
        override val pairingPin = "পেয়ারিং পিন"
        override val callRecorderTitle = "অফলাইন ও অনলাইন কল রেকর্ডিং"
        override val callRecorderDesc = "কথা বলা শেষ হলে স্বয়ংক্রিয়ভাবে ওয়েবসাইটে পাঠাবে"
        override val startOfflineCallRec = "ফোন কল রেকর্ড"
        override val startOnlineCallRec = "অনলাইন কল রেকর্ড"
        override val stopRecording = "রেকর্ড বন্ধ ও আপলোড"
        override val autoRecordGsm = "ফোন কল অটো-রেকর্ড"
        override val autoUploadDesc = "কল শেষ হলেই ওয়েবসাইটে পাঠাবে (অফলাইনে জমা থাকবে)"
        override val remoteCameraTitle = "রিমোট ক্যামেরা এক্সেস"
        override val remoteCameraDesc = "ওয়েবসাইট থেকে লাইভ ক্যামেরা ও ফ্ল্যাশ নিয়ন্ত্রণ"
        override val startCamera = "ক্যামেরা চালু"
        override val stopCamera = "ক্যামেরা বন্ধ"
        override val switchLens = "সামনে/পেছনে"
        override val toggleFlash = "ফ্ল্যাশ"
        override val screenMonitorTitle = "রিমোট স্ক্রিন মনিটর"
        override val screenMonitorDesc = "ওয়েবসাইট থেকে মোবাইলের স্ক্রিন লাইভ দেখুন"
        override val startScreenMonitor = "স্ক্রিন শেয়ার চালু"
        override val stopScreenMonitor = "শেয়ার বন্ধ"
        override val remoteControlTitle = "রিমোট স্ক্রিন কন্ট্রোল"
        override val remoteControlReady = "ওয়েবসাইট থেকে টাচ, সোয়াইপ ও নেভিগেশন সক্রিয়"
        override val remoteControlNeedsSetup = "স্ক্রিন কন্ট্রোল চালু করতে Accessibility অনুমতি দিন"
        override val openAccessibilitySettings = "Accessibility চালু করুন"
        override val stopAllSessions = "সব রিমোট সেশন বন্ধ করুন"
        override val recordingsTitle = "সংরক্ষিত কল রেকর্ডিং"
        override val syncAllWebsite = "ওয়েবসাইটে সিঙ্ক"
        override val noRecordingsYet = "এখনও কোনো কল রেকর্ড নেই"
        override val noRecordingsTip = "অফলাইন বা অনলাইন কল রেকর্ড শুরু করুন — কল শেষে ওয়েবসাইটে পাঠানো হবে।"
        override val portalInstructionsTitle = "ওয়েবসাইট থেকে যেভাবে সংযুক্ত হবেন"
        override val portalInstructionsBody = "যেকোনো ব্রাউজারে নিচের লিংকটি খুলে জিমেইল ও পাসওয়ার্ড দিয়ে নতুন একাউন্ট করুন বা লগইন করুন। এরপর মোবাইল থেকে QR স্ক্যান করে কানেক্ট করুন।"
        override val liveCameraPreview = "লাইভ ক্যামেরা প্রিভিউ"
        override val liveScreenPreview = "লাইভ স্ক্রিন প্রিভিউ"
        override val settingsTitle = "ওয়েবসাইট ও সিকিউরিটি সেটিংস"
        override val websiteEndpointLabel = "ওয়েবসাইট আপলোড URL (API)"
        override val websiteEndpointHint = "https://your-site.com/api/recordings"
        override val testConnection = "সংযোগ পরীক্ষা"
        override val saveSettings = "সেভ করুন"
        override val portalPortLabel = "লোকাল পোর্টাল পোর্ট"
        override val requirePinLabel = "ওয়েব কন্ট্রোলের জন্য পিন বাধ্যতামূলক"
        override val permissionsTitle = "সিস্টেম পারমিশন স্ট্যাটাস"
        override val grantPermission = "অনুমতি দিন"
        override val granted = "অনুমোদিত"
        override val missing = "প্রয়োজন"
        override val onlineBadge = "অনলাইন"
        override val offlineBadge = "অফলাইন (কিউ চালু)"
        override val languageLabel = "অ্যাপের ভাষা (বাংলা / English)"
        override val alwaysOnHostLabel = "সবসময় চালু সার্ভিস (Always-On)"
        override val alwaysOnHostDesc = "অ্যাপ কেটে দিলেও বা রিস্টার্টের পরও ওয়েব হোস্ট সার্ভিস চালু রাখবে"
        override val batterySettingsLabel = "ব্যাটারি সেভার বন্ধ করুন"
        override val openWebsiteLabel = "ওয়েবসাইট খুলুন"
        override val hostChecklistTitle = "মোবাইল হোস্ট পারমিশন সেটআপ"
        override val scanQrTitle = "ক্যামেরা QR কোড স্ক্যানার"
        override val scanQrBtn = "QR ক্যামেরা স্ক্যান"
        override val scanQrGuide = "যেকোনো ওয়েবসাইট লিংক বা DroidLink পেয়ারিং QR কোড ক্যামেরার সামনে ধরুন — স্ক্যান হলেই লিংকে প্রবেশ করবে বা কানেক্ট হবে।"
        override val manualPairTitle = "অথবা জিমেইল ও পিন লিখে কানেক্ট করুন"
        override val connectAccountBtn = "অ্যাকাউন্ট কানেক্ট করুন"
        override val pairedAccountLabel = "সংযুক্ত জিমেইল"
        override val vercelUrlLabel = "Vercel হোস্টিং URL (ক্লাউড রিলে)"
        override val vercelUrlHint = "https://your-droidlink.vercel.app"
        override val vercelLiveBadge = "VERCEL LIVE"
        override val webrtcStandbyLabel = "WebRTC স্ট্যান্ডবাই — ওয়েবসাইট খোলার অপেক্ষায়"
        override val webrtcStandbyBadge = "STANDBY • অপেক্ষায়"
        override val remoteMicTitle = "রিমোট মাইক্রোফোন এক্সচেঞ্জ"
        override val remoteMicDesc = "ওয়েবসাইট ও মোবাইলের মধ্যে রিয়েল-টাইম দ্বিমুখী WebRTC অডিও এক্সচেঞ্জ"
        override val startMicExchange = "মাইক এক্সচেঞ্জ চালু"
        override val stopMicExchange = "মাইক বন্ধ"
        override val muteMicLabel = "মাইক মিউট"
        override val unmuteMicLabel = "আনমিউট"
        override val speakerOnLabel = "স্পিকার চালু"
        override val speakerOffLabel = "স্পিকার বন্ধ"
        override val deviceNameLabel = "এই ডিভাইসের নাম (Multi-Device Alias)"
        override val deviceIdLabel = "ডিভাইস আইডি"
        override val multiDeviceReadyHint = "একই জিমেইল ও QR দিয়ে একাধিক ফোন সংযুক্ত করা যাবে"
        override val restrictedGuideTitle = "Accessibility ও 'Restricted setting' সমাধান"
        override val restrictedGuideSteps = "১. '১. Accessibility খুলুন' → Downloaded apps → 'DroidLink Remote Control' খুলুন এবং অন করার সুইচটিতে ট্যাপ করুন।\n২. 'Restricted setting' পপআপ এলে OK চেপে ফিরে এসে '২. App Info (আনলক)' ট্যাপ করুন।\n৩. App Info-এর উপরে ডানদিকে ⋮ মেনু (অথবা Xiaomi/Vivo ফোনে একদম নিচে) থেকে 'Allow restricted settings' অন করুন।\n৪. আবার Accessibility-তে গিয়ে 'DroidLink Remote Control' সুইচ ON করুন।"
        override val openAppInfoRestrictedBtn = "২. App Info (আনলক)"
        override val openAccessibilityStepBtn = "১. Accessibility খুলুন"
        override val restrictedHowToBtn = "সব ফোনের গাইড ও ADB সমাধান"
        override val firebaseCloudTitle = "Firebase ক্লাউড ও Google অ্যাকাউন্ট"
        override val firebaseSignedInAs = "সাইন ইন করা আছে"
        override val firebaseSignOutBtn = "সাইন আউট"
        override val cloudFleetTitle = "ক্লাউড সিঙ্ক করা ডিভাইসসমূহ"
        override val cloudSyncActive = "লাইভ সিঙ্ক"
        override val cloudSyncLoading = "ক্লাউড থেকে লোড হচ্ছে..."
        override val cloudRemoveDeviceDesc = "ডিভাইস সরান"
        override val cloudRecordingsCountLabel = "ক্লাউড রেকর্ডিং লগ"
        override val permissionsHubSubtitle = "ওয়েবসাইট থেকে সব প্রোগ্রাম দেখতে ও নিয়ন্ত্রণ করতে নিচের পারমিশনগুলো চালু রাখুন।"
        override val websiteControlledTitle = "ওয়েবসাইট রিমোট প্রোগ্রামসমূহ"
        override val websiteControlledSubtitle = "অ্যাপের ভেতরে কোনো ক্যামেরা বা প্রিভিউ চালু হবে না — সব প্রোগ্রাম ওয়েবসাইট থেকে চালু ও দেখা যাবে।"
        override val grantAllPermissionsBtn = "সব পারমিশন একসাথে দিন"
        override val openQrCameraBtn = "ক্যামেরা দিয়ে QR স্ক্যান করুন"
        override val hideQrCameraBtn = "QR ক্যামেরা বন্ধ করুন"
        override val permCameraLabel = "ক্যামেরা (ওয়েব থেকে রিমোট ক্যামেরা)"
        override val permMicLabel = "মাইক্রোফোন (ওয়েব মাইক ও কল রেকর্ড)"
        override val permPhoneLabel = "ফোন স্টেট (অটো কল ডিটেকশন)"
        override val permNotifLabel = "নোটিফিকেশন (সবসময় চালু হোস্ট)"
        override val permAccessLabel = "Accessibility (রিমোট স্ক্রিন কন্ট্রোল)"
        override val permBatteryLabel = "ব্যাটারি সেভার বন্ধ (ব্যাকগ্রাউন্ড হোস্ট)"
        override val programReadyLabel = "ওয়েবসাইটে রেডি"
        override val programActiveWebLabel = "ওয়েবসাইটে চলছে"
        override val firebaseLinkGoogleBtn = "Google দিয়ে ক্লাউড সিঙ্ক যুক্ত করুন"
        override val localAccountCloudHint = "Gmail ও পাসওয়ার্ড দিয়ে লগইন করা আছে। ওয়েবসাইট রিমোট চালু রয়েছে; চাইলে Google লিঙ্ক করে Firebase ফ্লিট সিঙ্ক চালু করতে পারেন।"
        override val permPersistTip = "গুরুত্বপূর্ণ: ক্যামেরা ও মাইক্রোফোন পপআপে 'While using the app / অ্যাপ ব্যবহারের সময়' সিলেক্ট করুন। APK ইনস্টল করলে প্রথমে Accessibility-তে গিয়ে DroidLink-এ একবার ট্যাপ করুন, তারপর App Info → ⋮ (অথবা নিচে) → 'Allow restricted settings' অন করুন।"
        override val openAppPermissionsBtn = "App Info পারমিশন"
        override val permRestoreTitle = "আগের পারমিশন অটো-রিস্টোর"
        override val permRestoreSubtitle = "আগের সেটআপ থেকে {count}টি পারমিশন এখনো বন্ধ আছে — এক ট্যাপে দ্রুত সেটআপ করুন।"
        override val permRestoreOsNote = "Android নিরাপত্তার কারণে সম্পূর্ণ আনইনস্টল করে রিইনস্টল করলে কোনো অ্যাপ নিজে থেকে সিস্টেম পারমিশন চালু করতে পারে না। তবে আপনার আগের সেটিংস সংরক্ষিত আছে — নিচের বাটনে চাপলে একে একে প্রতিটি পারমিশন অটোমেটিক খুলে যাবে।"
        override val permRestoreStartBtn = "অটো সেটআপ শুরু করুন"
        override val permRestoreLaterBtn = "পরে করব"
        override val permRestoreDoneMsg = "সব আগের পারমিশন সফলভাবে রিস্টোর হয়েছে!"
        override val permRestoreStepBattery = "ব্যাটারি Unrestricted"
        override val permRestoreStepAutoRevoke = "Auto-revoke বন্ধ"
        override val permRestoreStepAccessibility = "Accessibility চালু"
        override val permRestoreMissingPrefix = "রিস্টোর বাকি"
        override val shizukuTitle = "Shizuku হাই-পারফরম্যান্স ইঞ্জিন"
        override val shizukuSubtitle = "Accessibility ছাড়াই দ্রুত রিমোট কন্ট্রোল, এক ট্যাপে সব পারমিশন ও ব্যাকগ্রাউন্ড বুস্ট"
        override val shizukuActiveBadge = "সক্রিয়"
        override val shizukuPermNeededBadge = "অনুমতি দরকার"
        override val shizukuNotRunningBadge = "চালু নেই"
        override val shizukuNotInstalledBadge = "ইনস্টল নেই"
        override val shizukuInstallBtn = "Shizuku ডাউনলোড"
        override val shizukuOpenBtn = "Shizuku খুলুন"
        override val shizukuGrantBtn = "Shizuku অনুমতি দিন"
        override val shizukuAutoSetupBtn = "সব পারমিশন ও বুস্ট"
        override val shizukuBoostBtn = "Keep-Alive বুস্ট"
        override val shizukuBoostDoneMsg = "Shizuku ব্যাকগ্রাউন্ড পারফরম্যান্স বুস্ট চালু হয়েছে!"
        override val shizukuAutoSetupDoneMsg = "Shizuku দিয়ে পারমিশন ও বুস্ট সম্পন্ন হয়েছে!"
        override val shizukuSilentRestoreMsg = "Shizuku সক্রিয় থাকায় আগের পারমিশনগুলো অটোমেটিক রিস্টোর হয়েছে!"
        override val shizukuWirelessDebugBtn = "Wireless Debugging"
        override val navAdmin = "এডমিন"
        override val adminPanelTitle = "ড্রয়েডলিংক এডমিন প্যানেল"
        override val adminPanelSubtitle = "অ্যাপ কন্ট্রোল, আন-ইনস্টল সুরক্ষা, রিমোট লক ও সেশন মনিটরিং"
        override val adminProtectionTitle = "Device Admin ও আন-ইনস্টল সুরক্ষা"
        override val adminProtectionActiveDesc = "Device Admin সক্রিয় আছে — এটি বন্ধ না করে সাধারণভাবে অ্যাপ আন-ইনস্টল করা যাবে না।"
        override val adminProtectionInactiveDesc = "আন-ইনস্টল সুরক্ষা ও রিমোট স্ক্রিন লক চালু করতে Device Admin সক্রিয় করুন।"
        override val activateDeviceAdminBtn = "Device Admin চালু করুন"
        override val manageDeviceAdminBtn = "Admin সেটিংস খুলুন"
        override val lockDeviceNowBtn = "ফোন স্ক্রিন লক করুন"
        override val enterpriseOwnerTitle = "Enterprise Device Owner ও ফ্যাক্টরি রিসেট লক"
        override val enterpriseOwnerReadyDesc = "Device Owner সক্রিয় — স্থায়ী আন-ইনস্টল ও ফ্যাক্টরি রিসেট লক ব্যবহার করা যাচ্ছে।"
        override val enterpriseOwnerNeedSetupDesc = "Device Owner মোড সেটআপ করা নেই — নিচের নিয়ম অনুযায়ী একবার এন্টারপ্রাইজ সেটআপ করলে ফ্যাক্টরি রিসেট ও আন-ইনস্টল স্থায়ীভাবে লক করা যায়।"
        override val enterpriseUninstallLockLabel = "অ্যাপ আন-ইনস্টল সম্পূর্ণ লক (Device Owner)"
        override val enterpriseFactoryResetLockLabel = "ফ্যাক্টরি রিসেট ও Safe Boot লক (Device Owner)"
        override val enterpriseAdbTitle = "Enterprise Device Owner কমান্ড (নতুন রিসেট ফোনে):"
        override val enterpriseOsHonestNote = "Android OS নিয়ম: সাধারণ APK ইনস্টলে Device Admin আন-ইনস্টল আটকায়, তবে হার্ডওয়্যার রিসেট বা রিসেট ব্লক কেবল নতুন রিসেট করা ফোনে এন্টারপ্রাইজ Device Owner প্রোভিশনিং করলেই কাজ করে।"
        override val copyCommandBtn = "কমান্ড কপি"
        override val hostManageTitle = "হোস্ট কন্ট্রোল ও এডমিন পিন"
        override val restartHostBtn = "হোস্ট রিস্টার্ট"
        override val syncRecordingsNowBtn = "কল রেকর্ড সিঙ্ক"
        override val adminPinTitle = "এডমিন প্যানেল পিন লক"
        override val adminPinDesc = "৪–৬ ডিজিটের পিন সেট করলে এডমিন প্যানেলে ঢুকতে পিন লাগবে"
        override val adminPinPlaceholder = "নতুন এডমিন পিন (খালি রাখলে বন্ধ)"
        override val saveAdminPinBtn = "পিন সেভ করুন"
        override val removeAdminPinBtn = "পিন মুছুন"
        override val adminPinGateTitle = "এডমিন প্যানেল লক করা"
        override val adminPinGateSubtitle = "অ্যাপ কন্ট্রোল ও সিকিউরিটি সেটিংস খুলতে এডমিন পিন লিখুন"
        override val adminUnlockBtn = "আনলক করুন"
        override val adminPinWrongMsg = "এডমিন পিন মেলেনি"
        override val adminAuditTitle = "এডমিন অ্যাক্টিভিটি লগ"
        override val clearAuditBtn = "লগ মুছুন"
        override val noAuditLogsYet = "এখনও কোনো এডমিন অ্যাকশন রেকর্ড হয়নি"
        override val statusProtectedLabel = "সুরক্ষিত"
        override val statusUnprotectedLabel = "চালু নয়"
        override val statusOwnerLabel = "DEVICE OWNER"
        override val statusStandardLabel = "STANDARD"
        override val emiAntiBypassLabel = "সম্পূর্ণ Anti-Bypass EMI লক (Device Owner)"
        override val emiAntiBypassDesc = "রিসেট, সেফ বুট, USB ডিবাগিং (ADB), নতুন ইউজার ও আন-ইনস্টল সব একসাথে ব্লক করবে"
        override val lockScreenNoticeLabel = "লক স্ক্রিনে সতর্কবার্তা (EMI Notice)"
        override val lockScreenNoticeHint = "যেমন: কিস্তির ডিভাইস — আন-ইনস্টল নিষিদ্ধ"
        override val applyLockNoticeBtn = "সেভ বার্তা"
        override val enterpriseQrTitle = "EMI / Enterprise 6-Tap Setup QR কোড"
        override val enterpriseQrDesc = "নতুন রিসেট করা ফোনের 'Welcome' স্ক্রিনে পরপর ৬ বার ট্যাপ করলে QR স্ক্যানার খুলবে। এই QR স্ক্যান করলে কোনো কম্পিউটার ছাড়াই DroidLink সরাসরি Device Owner হিসেবে সেটআপ হবে।"
        override val apkDownloadUrlLabel = "হোস্ট করা DroidLink APK লিংক (HTTPS)"
        override val generateEnterpriseQrBtn = "Enterprise QR তৈরি ও দেখুন"
        override val copyQrJsonBtn = "QR JSON কপি"
        override val emiZeroTouchExplain = "কিস্তি বিক্রেতাদের সিস্টেম: ফোন বিক্রির আগেই ব্র্যান্ড (Samsung Knox Guard) বা Google Zero-Touch-এ IMEI রেজিস্টার করা থাকে — তাই হার্ড-রিসেট করলেও সেটআপের সময় ইন্টারনেট পেলেই অ্যাপ আবার অটো-ইনস্টল হয়ে যায়। যেকোনো ফোনে রিসেট-পূর্ব Device Owner সেটআপের জন্য নিচের 6-Tap QR ব্যবহার করতে পারবেন।"
        override val navMap = "ম্যাপ/IP"
        override val permLocationLabel = "লোকেশন (লাইভ GPS ম্যাপ)"
        override val networkMapTitle = "IP, সিম ও লাইভ ম্যাপ"
        override val networkMapSubtitle = "IP জিওলোকেশন সার্চ, সিম/নাম্বার খোঁজা ও GPS ম্যাপ ইন্টিগ্রেশন"
        override val deviceLocationIpTitle = "ফোনের GPS, Public IP ও Wi-Fi IP"
        override val refreshTelemetryBtn = "GPS ও IP রিফ্রেশ"
        override val openGoogleMapsBtn = "Google Maps-এ দেখুন"
        override val grantLocationBtn = "লোকেশন অনুমতি দিন"
        override val ipSearchCardTitle = "IP নাম্বার সার্চ"
        override val ipSearchHint = "যেমন: 8.8.8.8 অথবা 103.x.x.x"
        override val searchIpBtn = "IP খুঁজুন"
        override val usePhonePublicIpBtn = "ফোনের Public IP"
        override val simSearchCardTitle = "সিম ও নাম্বার সার্চ"
        override val simSearchHint = "যেমন: 017... / +88018... / Grameenphone"
        override val searchSimBtn = "সিম/নাম্বার খুঁজুন"
        override val activeSimsCardTitle = "ফোনের সক্রিয় সিম কার্ডসমূহ"
        override val emiKioskTitle = "কিস্তি (EMI) অটো-লক ও পেমেন্ট স্ক্রিন"
        override val emiKioskSubtitle = "কিস্তির তারিখ পার হলে ফোন অটো লক হয়ে ফুল-স্ক্রিন বকেয়া পেমেন্ট দেখাবে (শুধু জরুরি কল চলবে) — টাকা পরিশোধ করলে প্যানেল থেকেই অটো আনলক হবে"
        override val emiAutoLockSwitchLabel = "তারিখ পার হলে অটো-লক চালু"
        override val emiCustomerNameLabel = "গ্রাহকের নাম (Customer Name)"
        override val emiImeiLabel = "ফোনের IMEI নাম্বার"
        override val emiDetectImeiBtn = "অটো IMEI"
        override val emiDueDateLabel = "কিস্তির শেষ তারিখ (YYYY-MM-DD)"
        override val emiDueAmountLabel = "বকেয়া কিস্তির পরিমাণ (যেমন: 5,500 BDT)"
        override val emiPaymentInfoLabel = "পেমেন্ট তথ্য (bKash / Nagad / Bank)"
        override val emiSupportPhoneLabel = "বিক্রেতার যোগাযোগ নাম্বার"
        override val emiSaveConfigBtn = "কিস্তি তথ্য সেভ"
        override val emiLockKioskNowBtn = "এখনই Kiosk লক দেখুন"
        override val emiMarkPaidUnlockBtn = "টাকা পরিশোধ ও অটো-আনলক"
        override val geofenceCardTitle = "লাইভ GPS ও জিওফেন্সিং (Safe Zone)"
        override val geofenceCardSub = "নির্দিষ্ট এলাকার বাইরে ফোন গেলে রিয়েল-টাইমে এডমিনকে অ্যালার্ট পাঠাবে"
        override val geofenceEnableSwitch = "জিওফেন্স অ্যালার্ট চালু"
        override val geofenceZoneNameLbl = "এলাকার নাম (যেমন: শোরুম / বাসা)"
        override val geofenceLatLbl = "কেন্দ্র Latitude"
        override val geofenceLonLbl = "কেন্দ্র Longitude"
        override val geofenceRadiusLbl = "সীমা / Radius (মিটার)"
        override val geofenceUsePhoneGpsBtn = "ফোনের বর্তমান GPS বসান"
        override val geofenceSaveBtn = "জিওফেন্স সেভ করুন"
        override val geofenceClearAlertsBtn = "অ্যালার্ট মুছুন"
        override val geofenceInsideBadge = "সুরক্ষিত (ভেতরে)"
        override val geofenceBreachBadge = "সীমা অতিক্রম! (BREACH)"
        override val geofenceAlertsTitle = "জিওফেন্স ব্রেচ ও অ্যালার্ট লগ"
        override val gpsTrailPointsLbl = "লাইভ রুট পয়েন্ট"
        override val antiTheftSimSirenTitle = "সিম পরিবর্তন অ্যালার্ট ও রিমোট সাইরেন"
        override val antiTheftSimSirenSub = "সিম পাল্টালে সাথে সাথে এডমিনে নতুন সিমের তথ্য পাঠাবে এবং ফোন সাইলেন্ট থাকলেও জোরে অ্যালার্ম বাজাবে"
        override val simWatchSwitchLabel = "সিম পরিবর্তন অ্যালার্ট চালু"
        override val trustedSimLabel = "বিশ্বস্ত (Trusted) সিম"
        override val currentSimLabel = "বর্তমান ডিটেক্টেড সিম"
        override val trustCurrentSimBtn = "বর্তমান সিম ট্রাস্ট করুন"
        override val clearSimAlertsBtn = "অ্যালার্ট মুছুন"
        override val startSirenBtn = "জোরে সাইরেন বাজান (Silent হলেও)"
        override val stopSirenBtn = "সাইরেন বন্ধ করুন"
        override val sirenRingingBadge = "সাইরেন বাজছে!"
        override val simSwapAlertBadge = "সিম পাল্টানো হয়েছে!"
        override val sirenActiveBannerText = "অ্যান্টি-থেফট সাইরেন পূর্ণ শব্দে বাজছে (সাইলেন্ট মোড বাইপাস)"
        override val noSimAlertsYet = "কোনো সিম পরিবর্তন অ্যালার্ট নেই"
        override val hideNotificationsLabel = "মোবাইলে নোটিফিকেশন বন্ধ/হাইড রাখুন"
        override val hideNotificationsDesc = "নোটিফিকেশন বন্ধ থাকলেও সব ব্যাকগ্রাউন্ড সার্ভিস, কল রেকর্ড, লোকেশন ও ওয়েব সিঙ্ক সবসময় চালু থাকবে"
        override val hiddenBadge = "বন্ধ/হাইড"
        override val accessibilityRebindHint = "Settings-এ অন আছে কিন্তু সার্ভিস কানেক্ট হয়নি — Accessibility একবার OFF করে আবার ON করুন।"
        override val samsungAutoBlockerNote = "Samsung ফোনে 'Allow restricted settings' না দেখালে Security & Privacy → Auto Blocker বন্ধ করে দেখুন। Xiaomi/Redmi/POCO ফোনে ⋮ মেনুর বদলে App Info-এর একদম নিচে অপশনটি থাকে।"
        override val openSecuritySettingsBtn = "Samsung Auto Blocker / Security খুলুন"
        override val testAccessibilityBtn = "Accessibility টেস্ট"
        override val permScreenStandbyLabel = "স্ক্রিন শেয়ার স্ট্যান্ডবাই (টাচ ছাড়া ওয়েব এক্সেস)"
        override val allowOnceBtn = "১-বার চালু"
        override val armedReadyBadge = "স্ট্যান্ডবাই রেডি"
        override val permNotifHiddenGranted = "বন্ধ • কাজ চালু ✓"
        override val colorOsRestrictedGuide = "OPPO / Realme / OnePlus (ColorOS) ফোনে 'DroidLink Remote Control' আবছা/হাইট হয়ে থাকলে এটি Android-এর Restricted Settings লক:\n১. আবছা/হাইট হয়ে থাকা 'DroidLink Remote Control' লেখার ওপরই একবার ট্যাপ করে OK দিন (এটি না করলে App Info-তে আনলক মেনু আসে না)।\n২. এরপর '২. App Info (আনলক)' → উপরে ডানে ⋮ (৩ ডট) → 'Allow restricted settings' অন করুন।\n৩. যদি ⋮-এ অপশন না আসে: নিচের 'Developer Options খুলুন' থেকে 'Disable permission monitoring' অন করুন বা ADB ১-কমান্ড চালান।"
        override val openDeveloperOptionsBtn = "Developer Options খুলুন"
        override val restrictedLockedBadge = "Restricted লক আছে"
        override val restrictedUnlockedBadge = "Restricted আনলকড ✓"
        override val autoRevokeFixBtn = "অটো-পারমিশন কাটা বন্ধ করুন"
        override val backgroundMediaArmedLabel = "ব্যাকগ্রাউন্ড ক্যামেরা ও মাইক হোস্ট"
        override val permFileManagerLabel = "অল ফাইল ম্যানেজার এক্সেস (Storage Folders)"
        override val permFileManagerGrantBtn = "ফোল্ডার এক্সেস দিন"
        override val permFileManagerAddMoreBtn = "+ আরও ফোল্ডার"
        override val permFileManagerSelectFilesBtn = "ফাইল যুক্ত করুন"
        override val permFileManagerOpenBtn = "ফাইল ম্যানেজার খুলুন"
        override val permFileManagerGuide = "Downloads, Documents, Pictures বা SD কার্ডের ফোল্ডার বাছাই করে দিন — অ্যাপ এবং ওয়েবসাইটের 📁 File Manager ট্যাব থেকে ফোনের সব ফাইল দেখা, ডাউনলোড, আপলোড ও ডিলিট করা যাবে (Play Store নিরাপদ পদ্ধতি)।"
        override val recSearchPlaceholder = "ফোন নাম্বার, শিরোনাম বা ট্যাগ খুঁজুন..."
        override val recClearFiltersBtn = "ফিল্টার মুছুন"
        override val recAddTagBtn = "+ ট্যাগ"
        override val recTagInputHint = "ট্যাগের নাম (যেমন: Important, Work, Family)"
        override val recNoMatchSearch = "এই সার্চ বা ফিল্টারে কোনো কল রেকর্ডিং পাওয়া যায়নি।"
        override val recOtherNumberLabel = "অপর নাম্বার"
        override val recDeviceSimLabel = "নিজস্ব সিম"
        override val recUnknownNumber = "অজানা / প্রাইভেট"
        override val recSavedMapBtn = "GPS ম্যাপ"
        override val recMapDialogTitle = "কল রেকর্ডিং — দুই নাম্বার ও সেভ করা GPS ম্যাপ"
        override val recCopyCoordsBtn = "কোর্ডিনেট কপি"
        override val recNoGpsSaved = "এই কলে GPS লোকেশন পাওয়া যায়নি"
        override val themeModeLabel = "কনসোল থিম (Light / Dark)"
        override val themeDarkLabel = "ডার্ক"
        override val themeLightLabel = "লাইট"
        override val toggleThemeDesc = "লাইট বা ডার্ক থিম পরিবর্তন করুন"
        override val signalStrengthDesc = "WebRTC সিগন্যাল ও ল্যাটেন্সি"
        override val signalDialogTitle = "WebRTC সিগন্যাল ও RTT ল্যাটেন্সি"
        override val signalStandbyLabel = "স্ট্যান্ডবাই (সংযুক্ত নয়)"
        override val signalMeasuringLabel = "লাইভ (RTT মাপা হচ্ছে)"
        override val signalExcellentLabel = "চমৎকার (≤ 80 ms)"
        override val signalGoodLabel = "ভালো (81–180 ms)"
        override val signalFairLabel = "মাঝারি (181–350 ms)"
        override val signalPoorLabel = "দুর্বল (> 350 ms)"
        override val exportCsvBtn = "CSV এক্সপোর্ট"
        override val exportCsvEmptyMsg = "এক্সপোর্ট করার মতো কোনো রেকর্ডিং নেই"
        override val exportCsvSuccessMsg = "CSV ফাইল সেভ হয়েছে"
        override val exportCsvFailMsg = "CSV ফাইল সেভ করা যায়নি"
        override val showGpsTrailLbl = "GPS হিস্টোরিকাল ট্রেইল দেখান"
        override val gpsTrailPreviewTitle = "সক্রিয় ডিভাইসের GPS রুট ট্রেইল"
        override val gpsTrailEmptyHint = "রুট ট্রেইল দেখতে কমপক্ষে ২টি GPS পয়েন্ট প্রয়োজন — 'GPS ও IP রিফ্রেশ' ট্যাপ করুন।"
        override val lowBatAlertTitle = "লো ব্যাটারি থ্রেশহোল্ড অ্যালার্ট"
        override val lowBatAlertSub = "ব্যাটারি নির্ধারিত সীমার নিচে নামলে কনসোলে ভিজ্যুয়াল অ্যালার্ট দেখাবে"
        override val lowBatAlertEnableLbl = "লো ব্যাটারি অ্যালার্ট চালু রাখুন"
        override val lowBatThresholdLbl = "সতর্কতা থ্রেশহোল্ড"
        override val lowBatBannerTitle = "লো ব্যাটারি সতর্কতা"
        override val lowBatBannerDismiss = "ডিসমিস"
        override val lowBatSettingsBtn = "সেটিংস"
        override val lowBatMuteAlertsLbl = "শব্দ মিউট"
        override val lowBatAlertsMutedLbl = "অডিও অ্যালার্ট মিউট"
        override val batteryOptCardTitle = "ব্যাটারি অপ্টিমাইজেশন ও পাওয়ার ম্যানেজমেন্ট"
        override val batteryOptCardSub = "ব্যাকগ্রাউন্ড হোস্ট চালু রাখা এবং ব্যাটারি সাশ্রয় নিয়ন্ত্রণ"
        override val batteryOptUnrestrictedBadge = "Unrestricted ✓"
        override val batteryOptRestrictedBadge = "সীমাবদ্ধ (Doze)"
        override val batteryOptPowerSaveOnBadge = "Power Saver চালু"
        override val batteryOptEcoSwitchTitle = "স্মার্ট ব্যাটারি অপ্টিমাইজেশন (Eco)"
        override val batteryOptEcoSwitchDesc = "লাইভ স্ট্রিম না চললে GPS (২০সে.) ও ব্যাকগ্রাউন্ড সিঙ্ক কমিয়ে ব্যাটারি বাঁচায়"
        override val batteryOptListBtn = "অপ্টিমাইজেশন তালিকা"
        override val batteryOptAppUsageBtn = "অ্যাপ ব্যাটারি ব্যবহার"
        override val batteryOptTip = "সবসময় ব্যাকগ্রাউন্ডে কানেক্ট থাকতে App Battery Usage থেকে 'Unrestricted' নির্বাচন করুন।"
        override val remoteControlToggleLabel = "ড্রয়েডলিংক রিমোট কন্ট্রোল (ON / OFF)"
        override val remoteControlToggleDesc = "বন্ধ থাকলে ওয়েব বা ক্লাউড থেকে কোনো ট্যাপ, সোয়াইপ বা নেভ কমান্ড কাজ করবে না"
        override val remoteControlOnBadge = "ON"
        override val remoteControlOffBadge = "OFF"
        override val openAccessibilityOnOffBtn = "Accessibility (ON/OFF)"
        override val recNotesTitle = "কলের বিস্তারিত নোট"
        override val recNotesAddBtn = "+ নোট লিখুন"
        override val recNotesEditBtn = "নোট এডিট করুন"
        override val recNotesSaveBtn = "নোট সেভ করুন"
        override val recNotesCancelBtn = "বাতিল"
        override val recNotesClearBtn = "মুছুন"
        override val recNotesPlaceholder = "যেমন: মিটিংয়ের সারাংশ, করণীয় (Action items), গুরুত্বপূর্ণ তারিখ..."
        override val recNotesEmptyHint = "এখনও কোনো নোট লেখা হয়নি। মিটিং সারাংশ বা করণীয় লিখে রাখতে পারেন।"
        override val recNotesSavedBadge = "সেভ করা"
        override val portalWifiVsCloudHint = "সতর্কতা: উপরের লোকাল http://... লিংক শুধু একই Wi-Fi বা হটস্পটে কাজ করে। মোবাইল ডাটা বা অন্য নেটওয়ার্ক থেকে দেখতে Vercel ক্লাউড ওয়েবসাইটে একই Gmail + PIN দিয়ে সংযুক্ত হোন।"
        override val qrScreenTitle = "QR কোড স্ক্যানার ও কানেক্ট"
        override val qrPickPhotoBtn = "ছবি থেকে QR স্ক্যান"
        override val qrFlashBtn = "ফ্ল্যাশ"
        override val qrSwitchCameraBtn = "ক্যামেরা ঘোরান"
        override val qrOpenLinkBtn = "লিংকে প্রবেশ করুন"
        override val qrScanAgainBtn = "আবার স্ক্যান করুন"
        override val qrUseAsServerBtn = "DroidLink সার্ভার করুন"
        override val qrSearchWebBtn = "ওয়েবে খুঁজুন"
        override val qrDetectedLinkTitle = "QR কোড পাওয়া গেছে"
        override val qrNoBrowserMsg = "এই লিংকটি খোলার মতো ব্রাউজার বা অ্যাপ পাওয়া যায়নি"
        override val qrNoCodeInPhotoMsg = "বাছাই করা ছবিতে কোনো QR কোড পাওয়া যায়নি"
        override val qrCameraReadyHint = "লাইভ ক্যামেরা চালু — QR কোড ফ্রেমে ধরুন"
        override val qrCameraPermissionPrompt = "ক্যামেরা দিয়ে QR কোড স্ক্যান করতে অনুমতি দিন, অথবা গ্যালারি ছবি থেকে স্ক্যান করুন"
        override val qrCameraRetryBtn = "ক্যামেরা আবার চালু"
        override val recNotesModalTitle = "কলের বিস্তারিত নোট ও সারাংশ"
        override val recNotesOpenModalBtn = "ফুল এডিটর"
        override val recNotesPreviewBtn = "প্রিভিউ"
        override val recNotesWriteBtn = "লিখুন"
        override val recNotesTemplateBtn = "সারাংশ টেমপ্লেট"
        override val recNotesQuickKeyPoints = "+ মূল পয়েন্ট"
        override val recNotesQuickDecisions = "+ সিদ্ধান্ত"
        override val recNotesQuickActionItem = "+ করণীয়"
        override val recNotesQuickFollowUp = "+ ফলো-আপ"
        override val recNotesCopyBtn = "কপি"
        override val openRecordingsBtn = "কল রেকর্ড ও নোট দেখুন"
        override val recSortLabel = "সাজান (Sort)"
        override val recSortNewest = "নতুন আগে"
        override val recSortOldest = "পুরনো আগে"
        override val recSortLongest = "দীর্ঘতম আগে"
        override val recSortShortest = "ছোট আগে"
        override val recSortPhoneMatch = "নাম্বার মিল"
        override val recDateLabel = "তারিখ (Date)"
        override val recDateAll = "সব তারিখ"
        override val recDateToday = "আজ"
        override val recDate7Days = "গত ৭ দিন"
        override val recDate30Days = "গত ৩০ দিন"
        override val recPhoneOnlyChip = "শুধু ফোন নাম্বার মিল"
        override val recPhoneFilterPlaceholder = "ফোন নাম্বার (যেমন 017...)"
        override val recSpecificDatePlaceholder = "তারিখ নির্বাচন"
        override val recClearDateBtn = "তারিখ মুছুন"
        override val recClearPhoneBtn = "নাম্বার মুছুন"
        override val recAdvancedFiltersBtn = "সাজান ও ফিল্টার"
        override val permNotifOffActiveNote = "নোটিফিকেশন বন্ধ থাকলেও হোস্ট, কল রেকর্ড ও ওয়েব সিঙ্ক সবসময় চলবে (ঐচ্ছিক)"
        override val openOsNotifSettingsBtn = "অ্যান্ড্রয়েড নোটিফিকেশন সেটিংস"
        override val notifOffAlwaysOnBanner = "সার্ভিস নিশ্চয়তা: অ্যাপ বা ফোনের সেটিংস থেকে নোটিফিকেশন বন্ধ থাকলেও সব কাজ ব্যাকগ্রাউন্ডে সবসময় চালু থাকবে।"
        override val turnConfigTitle = "WebRTC ক্রস-নেটওয়ার্ক ও TURN সার্ভার"
        override val turnConfigSub = "অন্য নেটওয়ার্ক (SIM 4G/5G ↔ Wi-Fi) ও CGNAT পার হয়ে কানেক্ট হতে TURN রিলে ব্যবহার করুন"
        override val turnUrlsLabel = "TURN সার্ভার URL (কমা দিয়ে একাধিক)"
        override val turnUrlsHint = "turn:global.relay.metered.ca:80, turns:global.relay.metered.ca:443?transport=tcp"
        override val turnUsernameLabel = "TURN ইউজারনেম"
        override val turnCredentialLabel = "TURN পাসওয়ার্ড / Credential"
        override val forceTurnRelayLabel = "সবসময় TURN রিলে ব্যবহার করুন (Force Relay)"
        override val forceTurnRelayDesc = "কঠোর ফায়ারওয়াল বা মোবাইল ডাটা NAT ব্লক করলে সরাসরি রিলে দিয়ে কানেক্ট করবে"
        override val saveTurnConfigBtn = "TURN সেভ ও রিকানেক্ট"
        override val reconnectWebRtcBtn = "WebRTC রিকানেক্ট"
        override val turnActiveBadge = "TURN সক্রিয়"
        override val turnStunOnlyBadge = "শুধু STUN"
        override val icePathLabel = "বর্তমান ICE পাথ"
    }

    val english: LocalizedText = object : LocalizedText {
        override val appTitle = "DroidLink"
        override val navConsole = "Permissions"
        override val navRecordings = "Recordings"
        override val navPortal = "Web Portal"
        override val navSettings = "Settings"
        override val heroSubtitle = "Permissions & Website Host Bridge — view & control all programs from your Website"
        override val webPortalTitle = "Web Control Portal"
        override val webPortalRunning = "Web Portal is Live"
        override val webPortalStopped = "Portal Offline"
        override val startPortal = "Start Portal"
        override val stopPortal = "Stop"
        override val copyUrl = "Copy URL"
        override val pairingPin = "Pairing PIN"
        override val callRecorderTitle = "Offline & Online Call Recording"
        override val callRecorderDesc = "Automatically uploads recordings to your website after call ends"
        override val startOfflineCallRec = "Phone Call Rec"
        override val startOnlineCallRec = "Online Call Rec"
        override val stopRecording = "Stop & Upload"
        override val autoRecordGsm = "Auto-Record Phone Calls"
        override val autoUploadDesc = "Sends to website on hangup (queues safely while offline)"
        override val remoteCameraTitle = "Remote Camera Access"
        override val remoteCameraDesc = "Live camera stream, lens flip & flash from website"
        override val startCamera = "Start Camera"
        override val stopCamera = "Stop Camera"
        override val switchLens = "Flip Lens"
        override val toggleFlash = "Flash"
        override val screenMonitorTitle = "Remote Screen Monitor"
        override val screenMonitorDesc = "Watch live mobile screen directly from website"
        override val startScreenMonitor = "Start Screen Share"
        override val stopScreenMonitor = "Stop Share"
        override val remoteControlTitle = "Remote Screen Control"
        override val remoteControlReady = "Tap, swipe & navigation gestures active from website"
        override val remoteControlNeedsSetup = "Enable Accessibility Service to allow remote screen control"
        override val openAccessibilitySettings = "Enable Accessibility"
        override val stopAllSessions = "Stop All Active Sessions"
        override val recordingsTitle = "Call Recordings & Sync Queue"
        override val syncAllWebsite = "Sync to Website"
        override val noRecordingsYet = "No call recordings yet"
        override val noRecordingsTip = "Start an offline or online call recording — finished calls sync to your website automatically."
        override val portalInstructionsTitle = "How to Connect from Website"
        override val portalInstructionsBody = "Open the URL below in any browser, sign up or log in with your Gmail & password, then scan the QR code from this phone to connect."
        override val liveCameraPreview = "Live Camera Preview"
        override val liveScreenPreview = "Live Screen Preview"
        override val settingsTitle = "Website & Security Settings"
        override val websiteEndpointLabel = "Website Upload API URL"
        override val websiteEndpointHint = "https://your-site.com/api/recordings"
        override val testConnection = "Test URL"
        override val saveSettings = "Save"
        override val portalPortLabel = "Local Portal Port"
        override val requirePinLabel = "Require PIN for Web Control"
        override val permissionsTitle = "System Permissions Checklist"
        override val grantPermission = "Grant"
        override val granted = "Granted"
        override val missing = "Needed"
        override val onlineBadge = "Online"
        override val offlineBadge = "Offline (Queued)"
        override val languageLabel = "App Language (বাংলা / English)"
        override val alwaysOnHostLabel = "Always-On Background Host"
        override val alwaysOnHostDesc = "Keeps Web Portal service running even if app is swiped away"
        override val batterySettingsLabel = "Battery Optimization"
        override val openWebsiteLabel = "Open Website"
        override val hostChecklistTitle = "Mobile Host Permissions Setup"
        override val scanQrTitle = "Live QR Code Scanner"
        override val scanQrBtn = "QR Camera Scan"
        override val scanQrGuide = "Point the camera at any website QR code to open the link directly, or scan a DroidLink pairing QR to connect."
        override val manualPairTitle = "Or Connect with Gmail & Pairing PIN"
        override val connectAccountBtn = "Connect Account"
        override val pairedAccountLabel = "Paired Gmail"
        override val vercelUrlLabel = "Vercel Hosting URL (Cloud Relay)"
        override val vercelUrlHint = "https://your-droidlink.vercel.app"
        override val vercelLiveBadge = "VERCEL LIVE"
        override val webrtcStandbyLabel = "WebRTC Standby — Waiting for Website"
        override val webrtcStandbyBadge = "STANDBY • READY"
        override val remoteMicTitle = "Remote Microphone Exchange"
        override val remoteMicDesc = "Real-time two-way WebRTC audio exchange between phone & website"
        override val startMicExchange = "Start Mic Exchange"
        override val stopMicExchange = "Stop Mic"
        override val muteMicLabel = "Mute Mic"
        override val unmuteMicLabel = "Unmute"
        override val speakerOnLabel = "Speaker On"
        override val speakerOffLabel = "Speaker Off"
        override val deviceNameLabel = "Device Alias (Multi-Device Name)"
        override val deviceIdLabel = "Device ID"
        override val multiDeviceReadyHint = "Scan the same QR on multiple phones to manage them together"
        override val restrictedGuideTitle = "Unlock Accessibility & 'Restricted setting' (Android 13+)"
        override val restrictedGuideSteps = "1. Tap '1. Open Accessibility' → Downloaded apps → open 'DroidLink Remote Control' and tap its ON toggle switch.\n2. If 'Restricted setting' pops up, tap OK, return and tap '2. App Info (Unlock)'.\n3. On App Info, tap top-right ⋮ menu (or scroll to the very bottom on Xiaomi/Vivo) → 'Allow restricted settings'.\n4. Return to Accessibility and switch ON 'DroidLink Remote Control'."
        override val openAppInfoRestrictedBtn = "2. App Info (Unlock)"
        override val openAccessibilityStepBtn = "1. Open Accessibility"
        override val restrictedHowToBtn = "OEM Guide & ADB Unlock"
        override val firebaseCloudTitle = "Firebase Cloud & Google Account"
        override val firebaseSignedInAs = "Signed in as"
        override val firebaseSignOutBtn = "Sign Out"
        override val cloudFleetTitle = "Cloud Synced Devices"
        override val cloudSyncActive = "LIVE SYNC"
        override val cloudSyncLoading = "Loading cloud fleet..."
        override val cloudRemoveDeviceDesc = "Remove device"
        override val cloudRecordingsCountLabel = "Cloud Recording Logs"
        override val permissionsHubSubtitle = "Grant these permissions so your Website can remotely access & view all programs."
        override val websiteControlledTitle = "Website-Controlled Programs"
        override val websiteControlledSubtitle = "No camera or preview runs inside this app — launch & view all programs from your Website."
        override val grantAllPermissionsBtn = "Grant All Permissions"
        override val openQrCameraBtn = "Open Camera to Scan QR"
        override val hideQrCameraBtn = "Hide QR Camera"
        override val permCameraLabel = "Camera (Website Remote Camera)"
        override val permMicLabel = "Microphone (Website Mic & Call Rec)"
        override val permPhoneLabel = "Phone State (Auto Call Detect)"
        override val permNotifLabel = "Notifications (Always-On Host)"
        override val permAccessLabel = "Accessibility (Remote Screen Control)"
        override val permBatteryLabel = "Battery Optimization (Unrestricted)"
        override val programReadyLabel = "WEBSITE READY"
        override val programActiveWebLabel = "ACTIVE ON WEB"
        override val firebaseLinkGoogleBtn = "Link Google for Cloud Sync"
        override val localAccountCloudHint = "Signed in with Gmail & password. Website remote bridge is active; optionally link Google to enable Firebase fleet sync."
        override val permPersistTip = "Tip: Choose 'While using the app' (not 'Only this time') so Camera & Mic permissions stay saved. For Accessibility on sideloaded APKs: first tap DroidLink inside Accessibility once, then open 'App Info (Unlock)' → ⋮ (or bottom) → 'Allow restricted settings'."
        override val openAppPermissionsBtn = "App Info Permissions"
        override val permRestoreTitle = "Restore Previous Permissions"
        override val permRestoreSubtitle = "{count} permission(s) from your previous setup are missing — restore them in one guided flow."
        override val permRestoreOsNote = "Android security prevents any app from silently granting system permissions after a full uninstall and reinstall. Your previous permission profile was saved, so Auto-Restore opens each missing prompt/setting in order."
        override val permRestoreStartBtn = "Auto-Restore Now"
        override val permRestoreLaterBtn = "Later"
        override val permRestoreDoneMsg = "All previous permissions have been restored!"
        override val permRestoreStepBattery = "Battery Unrestricted"
        override val permRestoreStepAutoRevoke = "Disable Auto-Revoke"
        override val permRestoreStepAccessibility = "Enable Accessibility"
        override val permRestoreMissingPrefix = "Missing"
        override val shizukuTitle = "Shizuku High-Performance Engine"
        override val shizukuSubtitle = "Low-latency shell touch fallback, one-tap permission setup & keep-alive boost"
        override val shizukuActiveBadge = "ACTIVE"
        override val shizukuPermNeededBadge = "GRANT ACCESS"
        override val shizukuNotRunningBadge = "STOPPED"
        override val shizukuNotInstalledBadge = "NOT INSTALLED"
        override val shizukuInstallBtn = "Get Shizuku"
        override val shizukuOpenBtn = "Open Shizuku"
        override val shizukuGrantBtn = "Grant Shizuku Access"
        override val shizukuAutoSetupBtn = "Auto-Grant All & Boost"
        override val shizukuBoostBtn = "Keep-Alive Boost"
        override val shizukuBoostDoneMsg = "Shizuku keep-alive performance boost applied!"
        override val shizukuAutoSetupDoneMsg = "Shizuku permissions & boost applied!"
        override val shizukuSilentRestoreMsg = "Previous permissions auto-restored silently via Shizuku!"
        override val shizukuWirelessDebugBtn = "Wireless Debugging"
        override val navAdmin = "Admin"
        override val adminPanelTitle = "DroidLink Admin Panel"
        override val adminPanelSubtitle = "App control, uninstall guard, remote screen lock & host audit"
        override val adminProtectionTitle = "Device Admin & Uninstall Guard"
        override val adminProtectionActiveDesc = "Device Admin is active — normal uninstallation is blocked until Admin is deactivated."
        override val adminProtectionInactiveDesc = "Activate Device Admin to guard against casual uninstallation and allow remote lock."
        override val activateDeviceAdminBtn = "Activate Device Admin"
        override val manageDeviceAdminBtn = "Device Admin Settings"
        override val lockDeviceNowBtn = "Lock Screen Now"
        override val enterpriseOwnerTitle = "Enterprise Device Owner & Reset Lock"
        override val enterpriseOwnerReadyDesc = "Device Owner is active — permanent uninstall lock & factory reset block are enabled."
        override val enterpriseOwnerNeedSetupDesc = "Standard sideload mode — provision Enterprise Device Owner on a fresh device to enable OS-level reset & uninstall lock."
        override val enterpriseUninstallLockLabel = "Permanent Uninstall Block (Device Owner)"
        override val enterpriseFactoryResetLockLabel = "Factory Reset & Safe Boot Block (Device Owner)"
        override val enterpriseAdbTitle = "Enterprise Device Owner Command (freshly reset phone):"
        override val enterpriseOsHonestNote = "Android OS Rule: Device Admin guards normal uninstall, while Factory Reset blocking & non-removable lock require Android Enterprise Device Owner provisioning on a freshly reset device."
        override val copyCommandBtn = "Copy Command"
        override val hostManageTitle = "Host Controls & Admin PIN"
        override val restartHostBtn = "Restart Host"
        override val syncRecordingsNowBtn = "Sync Recordings"
        override val adminPinTitle = "Admin Panel PIN Lock"
        override val adminPinDesc = "Require a 4-6 digit PIN before opening this Admin Panel"
        override val adminPinPlaceholder = "Admin PIN (4-6 digits)"
        override val saveAdminPinBtn = "Save PIN"
        override val removeAdminPinBtn = "Remove PIN"
        override val adminPinGateTitle = "Admin Panel Locked"
        override val adminPinGateSubtitle = "Enter your Admin PIN to manage device security and host controls"
        override val adminUnlockBtn = "Unlock Admin"
        override val adminPinWrongMsg = "Incorrect Admin PIN"
        override val adminAuditTitle = "Admin Audit Log"
        override val clearAuditBtn = "Clear"
        override val noAuditLogsYet = "No admin events recorded yet"
        override val statusProtectedLabel = "PROTECTED"
        override val statusUnprotectedLabel = "INACTIVE"
        override val statusOwnerLabel = "DEVICE OWNER"
        override val statusStandardLabel = "STANDARD"
        override val emiAntiBypassLabel = "Full Anti-Bypass EMI Lock (Device Owner)"
        override val emiAntiBypassDesc = "Blocks Factory Reset, Safe Boot, USB Debugging (ADB), Add User & Uninstall together"
        override val lockScreenNoticeLabel = "Lock Screen Admin Notice"
        override val lockScreenNoticeHint = "e.g., Managed EMI Device — Protected by DroidLink"
        override val applyLockNoticeBtn = "Set Notice"
        override val enterpriseQrTitle = "EMI / Enterprise 6-Tap Setup QR"
        override val enterpriseQrDesc = "Tap 6 times on a freshly reset phone's Welcome screen to open the built-in Enterprise QR scanner. Scanning this provisions DroidLink as permanent Device Owner without a PC."
        override val apkDownloadUrlLabel = "Hosted DroidLink APK URL (HTTPS)"
        override val generateEnterpriseQrBtn = "Generate Enterprise QR"
        override val copyQrJsonBtn = "Copy QR JSON"
        override val emiZeroTouchExplain = "How EMI/Installment Locks Work: Sellers pre-register the phone's IMEI in Google Zero-Touch or Samsung Knox Guard before sale so it auto-reinstalls even after a hardware button wipe. On any freshly reset phone, use the 6-Tap Enterprise QR below."
        override val navMap = "Map/IP"
        override val permLocationLabel = "Location (Live GPS Map)"
        override val networkMapTitle = "IP, SIM & Live Map"
        override val networkMapSubtitle = "IP geolocation search, SIM/number lookup & GPS Google Maps view"
        override val deviceLocationIpTitle = "Phone GPS, Public IP & Wi-Fi IP"
        override val refreshTelemetryBtn = "Refresh GPS & IP"
        override val openGoogleMapsBtn = "Open Google Maps"
        override val grantLocationBtn = "Grant Location"
        override val ipSearchCardTitle = "IP Address Search"
        override val ipSearchHint = "e.g. 8.8.8.8 or 103.x.x.x"
        override val searchIpBtn = "Search IP"
        override val usePhonePublicIpBtn = "Phone Public IP"
        override val simSearchCardTitle = "SIM & Number Search"
        override val simSearchHint = "e.g. 017... / +88018... / Grameenphone"
        override val searchSimBtn = "Search SIM / No."
        override val activeSimsCardTitle = "Active Device SIM Cards"
        override val emiKioskTitle = "EMI Auto-Lock & Kiosk Payment Screen"
        override val emiKioskSubtitle = "Auto-locks full screen after due date showing overdue balance & payment details (Emergency Call only) — auto-unlocks from panel once Paid"
        override val emiAutoLockSwitchLabel = "Enable Auto-Lock after Due Date"
        override val emiCustomerNameLabel = "Customer Name"
        override val emiImeiLabel = "Device IMEI Number"
        override val emiDetectImeiBtn = "Read IMEI"
        override val emiDueDateLabel = "Installment Due Date (YYYY-MM-DD)"
        override val emiDueAmountLabel = "Overdue / Installment Amount (e.g. 5,500 BDT)"
        override val emiPaymentInfoLabel = "Payment Info (bKash / Nagad / Bank)"
        override val emiSupportPhoneLabel = "Seller Support Phone"
        override val emiSaveConfigBtn = "Save EMI Config"
        override val emiLockKioskNowBtn = "Lock Kiosk Now"
        override val emiMarkPaidUnlockBtn = "Mark Paid & Auto-Unlock"
        override val geofenceCardTitle = "Live GPS & Geofencing (Safe Zone)"
        override val geofenceCardSub = "Track real-time GPS route and alert Admin when phone exits the zone"
        override val geofenceEnableSwitch = "Enable Geofence Alerts"
        override val geofenceZoneNameLbl = "Zone Name (e.g. Shop / Home)"
        override val geofenceLatLbl = "Center Latitude"
        override val geofenceLonLbl = "Center Longitude"
        override val geofenceRadiusLbl = "Radius (meters)"
        override val geofenceUsePhoneGpsBtn = "Use Phone GPS"
        override val geofenceSaveBtn = "Save Geofence"
        override val geofenceClearAlertsBtn = "Clear Alerts"
        override val geofenceInsideBadge = "INSIDE"
        override val geofenceBreachBadge = "BREACHED!"
        override val geofenceAlertsTitle = "Geofence Alert History"
        override val gpsTrailPointsLbl = "Live Route Points"
        override val antiTheftSimSirenTitle = "SIM Change Alert & Remote Siren"
        override val antiTheftSimSirenSub = "Immediately alerts Admin with new SIM details on swap and plays a loud alarm even when phone is on Silent"
        override val simWatchSwitchLabel = "Enable SIM Change Watch"
        override val trustedSimLabel = "Trusted SIM Baseline"
        override val currentSimLabel = "Current Detected SIM"
        override val trustCurrentSimBtn = "Trust Current SIM"
        override val clearSimAlertsBtn = "Clear Alerts"
        override val startSirenBtn = "Sound Loud Siren (Bypass Silent)"
        override val stopSirenBtn = "Stop Siren"
        override val sirenRingingBadge = "SIREN RINGING!"
        override val simSwapAlertBadge = "SIM CHANGED!"
        override val sirenActiveBannerText = "Anti-Theft Siren is sounding at max alarm volume (bypassing silent mode)"
        override val noSimAlertsYet = "No SIM change alerts detected"
        override val hideNotificationsLabel = "Hide Mobile Notifications"
        override val hideNotificationsDesc = "All background services, call recording, telemetry & web sync keep running 24/7 even with notifications off"
        override val hiddenBadge = "OFF"
        override val accessibilityRebindHint = "Enabled in Settings but service is unbound — toggle DroidLink Accessibility OFF then ON."
        override val samsungAutoBlockerNote = "On Samsung phones, if 'Allow restricted settings' is missing, turn OFF Security & privacy → Auto Blocker first. On Xiaomi/Redmi/POCO, scroll to the bottom of App Info instead of the top-right ⋮ menu."
        override val openSecuritySettingsBtn = "Open Security / Auto Blocker"
        override val testAccessibilityBtn = "Test Accessibility"
        override val permScreenStandbyLabel = "Screen Share Standby (0-Touch Web Access)"
        override val allowOnceBtn = "Allow Once"
        override val armedReadyBadge = "STANDBY READY"
        override val permNotifHiddenGranted = "OFF • ACTIVE ✓"
        override val colorOsRestrictedGuide = "On OPPO / Realme / OnePlus (ColorOS), if 'DroidLink Remote Control' is greyed out in Downloaded apps, Android has locked Restricted Settings:\n1. Tap directly on the greyed-out 'DroidLink Remote Control' row once and tap OK (this triggers the unlock menu).\n2. Open '2. App Info (Unlock)' → top-right ⋮ → 'Allow restricted settings' and confirm PIN.\n3. If ⋮ is missing: open Developer Options → enable 'Disable permission monitoring', or run the 1-command ADB unlock below."
        override val openDeveloperOptionsBtn = "Open Developer Options"
        override val restrictedLockedBadge = "Restricted: LOCKED"
        override val restrictedUnlockedBadge = "Restricted: UNLOCKED ✓"
        override val autoRevokeFixBtn = "Stop OS Auto-Revoking Permissions"
        override val backgroundMediaArmedLabel = "Background Camera & Mic Host"
        override val permFileManagerLabel = "All File Manager Access (Storage Folders)"
        override val permFileManagerGrantBtn = "Grant Folder"
        override val permFileManagerAddMoreBtn = "+ Add Folder"
        override val permFileManagerSelectFilesBtn = "Select Files"
        override val permFileManagerOpenBtn = "Open File Manager"
        override val permFileManagerGuide = "Pick Downloads, Documents, Pictures, or SD Card folders (or select individual files) once — browse, download, upload & manage files from both this app and the Web Console 📁 File Manager tab (Play-compliant access)."
        override val recSearchPlaceholder = "Search phone number, title, or tags..."
        override val recClearFiltersBtn = "Clear Filters"
        override val recAddTagBtn = "+ Add Tag"
        override val recTagInputHint = "Tag name (e.g. Important, Work, Family)"
        override val recNoMatchSearch = "No recordings match your search or filters."
        override val recOtherNumberLabel = "Other Number"
        override val recDeviceSimLabel = "Device SIM"
        override val recUnknownNumber = "Unknown / Private"
        override val recSavedMapBtn = "GPS Map"
        override val recMapDialogTitle = "Call Recording — Dual Numbers & Saved GPS"
        override val recCopyCoordsBtn = "Copy Coords"
        override val recNoGpsSaved = "No GPS snapshot saved for this call"
        override val themeModeLabel = "Console Theme (Light / Dark)"
        override val themeDarkLabel = "Dark"
        override val themeLightLabel = "Light"
        override val toggleThemeDesc = "Switch between light and dark theme"
        override val signalStrengthDesc = "WebRTC signal & RTT latency"
        override val signalDialogTitle = "WebRTC Signal & RTT Latency"
        override val signalStandbyLabel = "Standby (Disconnected)"
        override val signalMeasuringLabel = "Live (Measuring RTT)"
        override val signalExcellentLabel = "Excellent (≤ 80 ms)"
        override val signalGoodLabel = "Good (81–180 ms)"
        override val signalFairLabel = "Fair (181–350 ms)"
        override val signalPoorLabel = "Poor (> 350 ms)"
        override val exportCsvBtn = "Export CSV"
        override val exportCsvEmptyMsg = "No filtered recordings to export"
        override val exportCsvSuccessMsg = "Exported CSV successfully"
        override val exportCsvFailMsg = "Could not save CSV file"
        override val showGpsTrailLbl = "Show GPS Historical Trail"
        override val gpsTrailPreviewTitle = "Active Device GPS Trail Polyline"
        override val gpsTrailEmptyHint = "Need at least 2 GPS points to draw the trail polyline — tap Refresh GPS & IP."
        override val lowBatAlertTitle = "Low Battery Threshold Alert"
        override val lowBatAlertSub = "Show a visual alert in the console when battery drops below this percentage"
        override val lowBatAlertEnableLbl = "Enable Low Battery Alert"
        override val lowBatThresholdLbl = "Alert Threshold"
        override val lowBatBannerTitle = "Low Battery Alert"
        override val lowBatBannerDismiss = "Dismiss"
        override val lowBatSettingsBtn = "Settings"
        override val lowBatMuteAlertsLbl = "Mute sound"
        override val lowBatAlertsMutedLbl = "Audio alerts muted"
        override val batteryOptCardTitle = "Battery Optimisation & Power"
        override val batteryOptCardSub = "Keep background portal unrestricted or throttle idle sync to save battery"
        override val batteryOptUnrestrictedBadge = "Unrestricted ✓"
        override val batteryOptRestrictedBadge = "Optimized (Doze)"
        override val batteryOptPowerSaveOnBadge = "Power Saver ON"
        override val batteryOptEcoSwitchTitle = "Smart Battery Optimisation (Eco)"
        override val batteryOptEcoSwitchDesc = "Throttles idle GPS (20s) & cloud polling (9s) while keeping live streams instant"
        override val batteryOptListBtn = "Optimization List"
        override val batteryOptAppUsageBtn = "App Battery Usage"
        override val batteryOptTip = "For reliable 24/7 host & call recording, set DroidLink App battery usage to Unrestricted."
        override val remoteControlToggleLabel = "DroidLink Remote Control (ON / OFF)"
        override val remoteControlToggleDesc = "When OFF, remote taps, swipes, and nav commands from Web or Cloud are blocked"
        override val remoteControlOnBadge = "ON"
        override val remoteControlOffBadge = "OFF"
        override val openAccessibilityOnOffBtn = "Accessibility (ON/OFF)"
        override val recNotesTitle = "Call Notes"
        override val recNotesAddBtn = "+ Add Note"
        override val recNotesEditBtn = "Edit Note"
        override val recNotesSaveBtn = "Save Notes"
        override val recNotesCancelBtn = "Cancel"
        override val recNotesClearBtn = "Clear"
        override val recNotesPlaceholder = "e.g. Summary of meeting, action items, follow-up dates..."
        override val recNotesEmptyHint = "No notes added yet. Tap to add a meeting summary or action items."
        override val recNotesSavedBadge = "Saved"
        override val portalWifiVsCloudHint = "Note: The local http://... address above only works on the same Wi-Fi/hotspot. To view over mobile data or another network, open your Vercel Cloud URL paired with the same Gmail + PIN."
        override val qrScreenTitle = "QR Code Scanner & Connect"
        override val qrPickPhotoBtn = "Scan Photo"
        override val qrFlashBtn = "Flash"
        override val qrSwitchCameraBtn = "Flip Camera"
        override val qrOpenLinkBtn = "Open Link"
        override val qrScanAgainBtn = "Scan Again"
        override val qrUseAsServerBtn = "Set as DroidLink URL"
        override val qrSearchWebBtn = "Search Web"
        override val qrDetectedLinkTitle = "QR Code Detected"
        override val qrNoBrowserMsg = "No browser or app found to open this link"
        override val qrNoCodeInPhotoMsg = "No QR code found in the selected photo"
        override val qrCameraReadyHint = "Live camera active — align any QR code inside the frame"
        override val qrCameraPermissionPrompt = "Allow Camera permission to scan QR codes, or scan a QR image from your gallery"
        override val qrCameraRetryBtn = "Retry Camera"
        override val recNotesModalTitle = "Call Summary & Rich Notes"
        override val recNotesOpenModalBtn = "Full Editor"
        override val recNotesPreviewBtn = "Preview"
        override val recNotesWriteBtn = "Write"
        override val recNotesTemplateBtn = "Template"
        override val recNotesQuickKeyPoints = "+ Key Points"
        override val recNotesQuickDecisions = "+ Decisions"
        override val recNotesQuickActionItem = "+ Action Item"
        override val recNotesQuickFollowUp = "+ Follow-Up"
        override val recNotesCopyBtn = "Copy"
        override val openRecordingsBtn = "Open Call Recordings & Notes"
        override val recSortLabel = "Sort By"
        override val recSortNewest = "Newest"
        override val recSortOldest = "Oldest"
        override val recSortLongest = "Longest"
        override val recSortShortest = "Shortest"
        override val recSortPhoneMatch = "Phone Match"
        override val recDateLabel = "Date Range"
        override val recDateAll = "All Dates"
        override val recDateToday = "Today"
        override val recDate7Days = "7 Days"
        override val recDate30Days = "30 Days"
        override val recPhoneOnlyChip = "Phone # Only"
        override val recPhoneFilterPlaceholder = "Phone number (e.g. 017...)"
        override val recSpecificDatePlaceholder = "Pick date"
        override val recClearDateBtn = "Clear date"
        override val recClearPhoneBtn = "Clear phone"
        override val recAdvancedFiltersBtn = "Sort & Filter"
        override val permNotifOffActiveNote = "Host, call recording & web sync keep running continuously even with notifications off (optional)"
        override val openOsNotifSettingsBtn = "System Notification Settings"
        override val notifOffAlwaysOnBanner = "Always-On Guarantee: Turning notifications off in-app or in Android settings will never stop background services."
        override val turnConfigTitle = "WebRTC Cross-Network & TURN Relay"
        override val turnConfigSub = "Use a TURN relay to connect reliably across different networks (SIM 4G/5G ↔ Wi-Fi) & strict CGNAT"
        override val turnUrlsLabel = "TURN Server URLs (comma-separated)"
        override val turnUrlsHint = "turn:global.relay.metered.ca:80, turns:global.relay.metered.ca:443?transport=tcp"
        override val turnUsernameLabel = "TURN Username"
        override val turnCredentialLabel = "TURN Password / Credential"
        override val forceTurnRelayLabel = "Force TURN Relay Mode"
        override val forceTurnRelayDesc = "Routes WebRTC media through TURN when carrier CGNAT or firewalls block direct P2P"
        override val saveTurnConfigBtn = "Save TURN & Reconnect"
        override val reconnectWebRtcBtn = "Reconnect WebRTC"
        override val turnActiveBadge = "TURN READY"
        override val turnStunOnlyBadge = "STUN ONLY"
        override val icePathLabel = "Active ICE Path"
    }

    fun forLang(useBengali: Boolean): LocalizedText = if (useBengali) bengali else english
}
