<div align="center">
  <img src="vercel-web/public/images/droidlink-logo.jpg" alt="DroidLink Logo" width="110" />
  <h1>DroidLink — Remote Android Host, WebRTC Studio & Cloud Console</h1>
  <p>
    <strong>Always-On Android Host · WebRTC Live Screen, Camera & Two-Way Mic Exchange · Call Recording + GPS Map & Google Drive Sync · Cloud File Manager · Multi-Device Fleet · Light & Dark Mode</strong>
  </p>

  <p>
    <img alt="Platform" src="https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024--36)-3DDC84?style=flat-square&logo=android&logoColor=white" />
    <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20M3-7F52FF?style=flat-square&logo=kotlin&logoColor=white" />
    <img alt="WebRTC" src="https://img.shields.io/badge/Streaming-WebRTC%20DataChannel%20%26%20Media-0EA5E9?style=flat-square" />
    <img alt="Vercel" src="https://img.shields.io/badge/Cloud-Vercel%20Serverless-000000?style=flat-square&logo=vercel&logoColor=white" />
    <img alt="Theme" src="https://img.shields.io/badge/Theme-Light%20%26%20Dark%20Mode-00E5A3?style=flat-square" />
    <img alt="CI/CD" src="https://img.shields.io/badge/Release-GitHub%20Actions%20APK-2088FF?style=flat-square&logo=githubactions&logoColor=white" />
  </p>

  <br />
  <img src="vercel-web/public/images/droidlink-hero.jpg" alt="DroidLink Remote Host & Cloud Control Center" width="100%" />
</div>

<br />

**DroidLink** একটি আধুনিক **বাংলা ও ইংরেজি (Bilingual)** অ্যান্ড্রয়েড রিমোট-অ্যাক্সেস হোস্ট অ্যাপ এবং ক্লাউড ওয়েব কনসোল সিস্টেম। একবার মোবাইল ডিভাইসে প্রয়োজনীয় পারমিশন দিয়ে চালু রাখলে অ্যাপটি ব্যাকগ্রাউন্ডে (এবং ফোন রিস্টার্ট হওয়ার পরও) সচল থাকে এবং আপনার **Vercel Cloud ওয়েবসাইট** অথবা **লোকাল ওয়েব পোর্টাল** থেকে সম্পূর্ণভাবে পরিচালনা করা যায়।

---

## ✨ মূল ফিচারসমূহ (Visual Feature Showcase)

### ১. 📞 কল রেকর্ডিং আর্কাইভ, ডুয়াল-নাম্বার GPS ম্যাপ ও Google Drive সিঙ্ক

<p align="center">
  <img src="docs/images/call_recording_gps_map.jpg" alt="Call Recording Archive with Waveform, GPS Route Map and Cloud Sync" width="92%" />
</p>

- **অটো ও ম্যানুয়াল কল রেকর্ডিং:** সেলের কল (Cellular) এবং অনলাইন (VoIP) কল শনাক্ত করে `.m4a` অডিও রেকর্ড ও লোকাল **Room Database**-এ সংরক্ষণ করে; কল শেষ হলেই স্বয়ংক্রিয়ভাবে ক্লাউড কনসোল ও **Google Drive**-এ সিঙ্ক হয়।
- **ফাইল ম্যানেজার থেকে গোপন (Hidden Privacy):** কল রেকর্ডিংগুলো ফোনের সাধারণ ফাইল ম্যানেজার এবং রিমোট ফাইল ম্যানেজার থেকে হাইড রাখা হয় — শুধুমাত্র DroidLink ওয়েব কনসোল ও অ্যাপের নিরাপদ আর্কাইভ থেকে শোনা ও দেখা যায়।
- **ডুয়াল-নাম্বার GPS ম্যাপ সংরক্ষণ:** প্রতিটি কল রেকর্ডিংয়ের সাথে **দুইটি নাম্বার (Host/Device ও Caller/Peer)** এবং কলের সময়ের **GPS লোকেশন ম্যাপ পিন** সুন্দরভাবে সেভ হয়; আলাদা **All Call Maps Overview** দিয়ে সব কল লোকেশন একসাথে দেখা যায়।
- **স্মার্ট সার্চ, মিনিমাম ডিউরেশন ফিল্টার ও কাস্টম ট্যাগ:**
  - ফোন নাম্বার, শিরোনাম বা কাস্টম ট্যাগ দিয়ে তাৎক্ষণিক **টেক্সট সার্চ**।
  - **Minimum Duration Filter** (`30s`, `1m`, `3m`, `5m`, `10m+` অথবা কাস্টম মিনিট)।
  - প্রতিটি রেকর্ডিংয়ে কাস্টম ট্যাগ (`Important`, `Work`, `Family` ইত্যাদি) যোগ/রিমুভ এবং কনফার্মেশন ডায়ালগসহ নিরাপদ **ডিলিট** সুবিধা।

---

### ২. 🖥️ WebRTC স্ক্রিন, রিমোট ক্যামেরা ও টু-ওয়ে মাইক্রোফোন এক্সচেঞ্জ

<table>
  <tr>
    <td align="center" width="33%">
      <img src="vercel-web/public/images/remote-screen.jpg" alt="WebRTC Remote Screen & Gesture Control" width="100%" />
      <br />
      <strong>🖥️ লাইভ স্ক্রিন ও কন্ট্রোল</strong>
      <br />
      <sub><code>MediaProjection</code> + WebRTC দিয়ে কম ল্যাটেন্সিতে লাইভ স্ক্রিন এবং Accessibility <code>DataChannel</code> দিয়ে Tap, Swipe, Scroll, Back, Home ও Recents কন্ট্রোল।</sub>
    </td>
    <td align="center" width="33%">
      <img src="vercel-web/public/images/remote-camera.jpg" alt="WebRTC Remote Camera Studio" width="100%" />
      <br />
      <strong>📷 রিমোট ক্যামেরা স্টুডিও</strong>
      <br />
      <sub>ওয়েব কনসোল থেকেই ফোনের Front ও Back ক্যামেরা লাইভ স্ট্রিমিং, রিয়েল-টাইম Flashlight/Torch টগল ও ক্যামেরা মাইক অডিও।</sub>
    </td>
    <td align="center" width="33%">
      <img src="vercel-web/public/images/remote-mic.jpg" alt="Two-Way Microphone Exchange & Master Volume" width="100%" />
      <br />
      <strong>🎙️ মাইক্রোফোন ও মাস্টার ভলিউম</strong>
      <br />
      <sub>টু-ওয়ে ইন্টারকম (Talk to Phone), লাইভ ওয়েভফর্ম ভিজ্যুয়ালাইজার, <code>.webm</code> ক্লিপ রেকর্ড এবং রিমোট <strong>Master Volume Slider</strong> (Media ও Notification ভলিউম কন্ট্রোল)।</sub>
    </td>
  </tr>
</table>

---

### ৩. 📁 অল ফাইল ম্যানেজার এক্সেস, জিওফেন্সিং ও এডমিন সুরক্ষা

<p align="center">
  <img src="docs/images/cloud_file_manager_security.jpg" alt="All File Manager Access, Geofencing and Admin Security" width="92%" />
</p>

- **📁 রিমোট অল ফাইল ম্যানেজার (Cloud File Relay):** যেকোনো স্থান থেকে ফোনের অনুমোদিত ফোল্ডার (Downloads, Documents, Pictures বা SD Card) ব্রাউজ, সার্চ, ডাউনলোড, আপলোড, নতুন ফোল্ডার তৈরি ও ডিলিট করা যায়। *(কল রেকর্ডিং ডিরেক্টরি সম্পূর্ণ হাইড থাকে)*।
- **🗺️ লাইভ GPS ম্যাপ, জিওফেন্স ও IP/SIM লুকআপ:** ফোনের লাইভ অবস্থান, **Safe Zone জিওফেন্স ব্রেচ অ্যালার্ট**, Public IP জিওলোকেশন সার্চ ও সক্রিয় সিম কার্ডের তথ্য।
- **🛡️ এডমিন প্যানেল ও অ্যান্টি-থেফট সুরক্ষা:**
  - **Device Admin** আন-ইনস্টল গার্ড, রিমোট স্ক্রিন লক ও কাস্টম লক স্ক্রিন নোটিশ।
  - **SIM Change Alert & Anti-Theft Siren:** সিম পরিবর্তন হলেই অ্যালার্ট এবং ফোন সাইলেন্ট থাকলেও জোরে সাইরেন বাজানো।
  - **EMI Kiosk Auto-Lock:** নির্ধারিত কিস্তির তারিখ পার হলে অটো Kiosk লক এবং পেমেন্ট সম্পন্ন হলে প্যানেল থেকেই অটো আনলক।

---

### ৪. 🌗 গ্লোবাল লাইট ও ডার্ক মোড + মাল্টি-ডিভাইস ফ্লিট

<p align="center">
  <img src="docs/images/light_dark_theme_showcase.jpg" alt="DroidLink Global Light and Dark Theme Showcase" width="92%" />
</p>

- **☀️🌙 ১-ক্লিক গ্লোবাল থিম টগল:** অ্যান্ড্রয়েড অ্যাপ (Top Bar, Sign-In, Settings), লোকাল ওয়েব পোর্টাল এবং Vercel ক্লাউড কনসোল — সব জায়গাতেই ব্র্যান্ডের **Emerald & Cyan** কালারের সাথে সামঞ্জস্যপূর্ণ **Light Mode** এবং **Dark Mode** সুইচ ও স্থায়ী সেভ সুবিধা।
- **📱 মাল্টিপল ডিভাইস ফ্লিট (Multi-Device Fleet):** একই Gmail ও Password অ্যাকাউন্টে QR কোড স্ক্যান করে একাধিক অ্যান্ড্রয়েড ফোন যুক্ত করুন এবং উপরের **Device Switcher** দিয়ে মুহূর্তেই ডিভাইস পরিবর্তন করে পরিচালনা করুন।
- **🔒 অলওয়েজ-অন সার্ভিস:** `WebPortalService` ও `BootCompletedReceiver`-এর মাধ্যমে রিস্টার্টের পরও ব্যাকগ্রাউন্ড কানেকশন সচল থাকে।

---

## 🏗️ প্রজেক্ট স্ট্রাকচার (Architecture & Folders)

| অংশ | বিবরণ |
|---|---|
| `app/` | Kotlin + Jetpack Compose (Material 3) অ্যান্ড্রয়েড অ্যাপ (`CallRecorderService`, `RemoteCameraService`, `ScreenMonitorService`, `RemoteMicService`, `WebPortalService`, `RemoteControlAccessibilityService`, `StorageFileManager`, `RemoteVolumeManager`, `GeofenceMonitor`, `EmiLockManager`, WebRTC Signaling ও Room Database) |
| `vercel-web/` | Vercel Serverless API (`api/_routes/auth.js`, `device.js`, `control.js`, `recordings.js`, `files.js`, `gdrive.js`, `lookup.js`, `pair.js`) ও ডার্ক/লাইট থিমযুক্ত WebRTC ওয়েব কনসোল (`public/index.html`) |
| `docs/images/` | README ও ডকুমেন্টেশনের ভিজ্যুয়াল শোকেস ইমেজসমূহ |
| `.github/workflows/` | GitHub Actions অটোমেটেড CI (`android-ci.yml`) ও APK রিলিজ পাইপলাইন (`release-apk.yml`) |
| `scripts/` | স্থায়ী রিলিজ সাইনিং কীস্টোর তৈরির হেল্পার স্ক্রিপ্ট (`generate-release-keystore.sh`) |

---

## 🚀 দ্রুত শুরু করার নিয়ম (Quick Start)

### ধাপ ১: Vercel ওয়েব কনসোল হোস্ট করুন
১. এই রিপোজিটরি GitHub-এ পুশ করে [Vercel](https://vercel.com)-এ **Add New Project** ক্লিক করুন।  
২. **Root Directory** হিসেবে `vercel-web` সিলেক্ট করে **Deploy** করুন।  
৩. *(সুপারিশকৃত)* প্রজেক্টের **Environment Variables / Storage**-এ নিচের ভেরিয়েবলগুলো যোগ করুন (যাতে সব সার্ভারলেস ইনস্ট্যান্সে একাউন্ট, ফ্লিট ডিভাইস, ফাইল রিলে ও রেকর্ডিং স্থায়ীভাবে সেভ থাকে):
   - `KV_REST_API_URL` এবং `KV_REST_API_TOKEN` (Upstash Redis / Vercel KV থেকে)
   - `SESSION_SECRET` (যেকোনো শক্তিশালী র‍্যান্ডম স্ট্রিং)
   - `GOOGLE_CLIENT_ID` ও `GOOGLE_CLIENT_SECRET` *(ঐচ্ছিক — অটো Google Drive কল রেকর্ডিং ব্যাকআপের জন্য)*

> বিস্তারিত Vercel ও Google Drive সেটআপ গাইড দেখুন: [`vercel-web/README.md`](vercel-web/README.md)

### ধাপ ২: মোবাইল অ্যাপ ইনস্টল ও কানেক্ট করুন
১. রিপোজিটরির [**Releases**](../../releases) পেজ থেকে সর্বশেষ `DroidLink-v...-release.apk` ডাউনলোড করে অ্যান্ড্রয়েড ফোনে ইনস্টল করুন।  
২. অ্যাপ ওপেন করে প্রয়োজনীয় পারমিশন দিন (**Camera, Microphone, Phone State, Location, Notifications, Accessibility Service, All File / Folder Access** এবং স্ক্রিন কাস্টিং কনসেন্ট)।  
৩. আপনার Vercel ওয়েবসাইটটি ব্রাউজারে খুলে **Gmail ও Password** দিয়ে নতুন একাউন্ট খুলুন বা লগইন করুন।  
৪. ওয়েবসাইটের **QR কোডটি** মোবাইল অ্যাপের **"QR স্ক্যান করে কানেক্ট"** দিয়ে স্ক্যান করুন — একাধিক ফোন যুক্ত করতে চাইলে অন্য ফোনেও একইভাবে স্ক্যান করুন!

> 💡 **Android 13+ এ Accessibility চালু করতে `"Restricted setting"` দেখালে:**  
> ১. আগে Accessibility থেকে **DroidLink Remote Control**-এ একবার ট্যাপ করুন (তারপর OK চাপুন)।  
> ২. অ্যাপের ভেতর থেকে **১. App Info (আনলক)** বাটনে (অথবা ফোনের *Settings → Apps → DroidLink*) গিয়ে ডানদিকের **`⋮` (৩ ডট)** মেনু থেকে **Allow restricted settings** অন করুন।  
> ৩. এরপর আবার **Accessibility → Downloaded apps → DroidLink Remote Control** চালু করুন।

---

## 📦 GitHub থেকে APK রিলিজ করার নিয়ম (Automated APK Releases)

এই রিপোজিটরিতে আগে থেকেই GitHub Actions দিয়ে APK বিল্ড ও রিলিজ করার ব্যবস্থা রয়েছে:

1. **১-ক্লিক রিলিজ (GitHub UI):**  
   **Actions → Release Android APK → Run workflow** থেকে ভার্সন নম্বর দিয়ে রান করলেই `DroidLink-vX.X.X-release.apk`, `DroidLink-vX.X.X-debug.apk` এবং `SHA-256` চেকসাম সরাসরি **Releases** পেজে পাবলিশ হবে।
2. **ট্যাগ পুশ করে রিলিজ:**  
   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```
3. **স্থায়ী রিলিজ সাইনিং (ঐচ্ছিক):**  
   `bash scripts/generate-release-keystore.sh my-upload-key.jks` চালিয়ে GitHub Secrets-এ `ANDROID_KEYSTORE_BASE64`, `STORE_PASSWORD` ও `KEY_PASSWORD` যোগ করলে প্রতিবার একই কী দিয়ে সাইন হবে।

> সম্পূর্ণ বাংলা গাইড দেখুন: [`GITHUB_RELEASE_GUIDE.md`](GITHUB_RELEASE_GUIDE.md)

---

## 🛠️ লোকাল বিল্ড (Local Android Build)

- **Requirements:** Android Studio / JDK 21 / Android SDK 36 (`minSdk 24`, `targetSdk 36`)
- **Debug APK বিল্ড:**
  ```bash
  ./gradlew :app:assembleDebug
  ```
- **Unit Tests রান:**
  ```bash
  ./gradlew :app:testDebugUnitTest
  ```

---

## 🔐 পারমিশন ও গোপনীয়তা (Permissions & Consent)

DroidLink-এ সব রিমোট অ্যাক্সেস ইউজারের স্পষ্ট অনুমতি ও ফোরগ্রাউন্ড সার্ভিসের মাধ্যমে পরিচালিত হয়:
- `CAMERA` & `RECORD_AUDIO` & `MODIFY_AUDIO_SETTINGS` — রিমোট ক্যামেরা, টু-ওয়ে মাইক্রোফোন এক্সচেঞ্জ ও মাস্টার ভলিউম কন্ট্রোলের জন্য
- `FOREGROUND_SERVICE_*` & `RECEIVE_BOOT_COMPLETED` — নিরবচ্ছিন্ন ব্যাকগ্রাউন্ড হোস্ট ও রিবুট রিকভারির জন্য
- `BIND_ACCESSIBILITY_SERVICE` — ইউজার-অনুমোদিত রিমোট স্ক্রিন ট্যাপ ও সোয়াইপ কন্ট্রোলের জন্য
- `READ_PHONE_STATE` & `READ_PHONE_NUMBERS` — কল শুরু/শেষ শনাক্ত ও ডুয়াল-নাম্বার রেকর্ডিং সিঙ্ক করার জন্য
- `ACCESS_FINE_LOCATION` & `ACCESS_COARSE_LOCATION` — কল রেকর্ডিং GPS ম্যাপ, লাইভ ডিভাইস ট্র্যাকিং ও জিওফেন্সিংয়ের জন্য
- `BIND_DEVICE_ADMIN` & Storage Access Framework — অনুমোদিত ডিভাইস অ্যাডমিন সুরক্ষা ও নিরাপদ ফোল্ডার-ভিত্তিক ফাইল ম্যানেজার এক্সেসের জন্য
