# DroidLink — Remote Android Host, WebRTC Studio & Cloud Sync

<p align="center">
  <strong>Always-On Android Remote Host · WebRTC Live Screen, Camera & Two-Way Mic Exchange · Call Recording Sync · Multi-Device Fleet · Vercel Cloud Console</strong>
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024--36)-3DDC84?style=flat-square&logo=android&logoColor=white" />
  <img alt="Language" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20M3-7F52FF?style=flat-square&logo=kotlin&logoColor=white" />
  <img alt="WebRTC" src="https://img.shields.io/badge/Streaming-WebRTC%20DataChannel%20%26%20Media-0EA5E9?style=flat-square" />
  <img alt="Cloud" src="https://img.shields.io/badge/Hosting-Vercel%20Serverless-000000?style=flat-square&logo=vercel&logoColor=white" />
  <img alt="CI/CD" src="https://img.shields.io/badge/Release-GitHub%20Actions%20APK-2088FF?style=flat-square&logo=githubactions&logoColor=white" />
</p>

**DroidLink** একটি আধুনিক **বাংলা ও ইংরেজি (Bilingual)** অ্যান্ড্রয়েড রিমোট-অ্যাক্সেস হোস্ট অ্যাপ এবং ক্লাউড ওয়েব কনসোল সিস্টেম। একবার মোবাইল ডিভাইসে প্রয়োজনীয় পারমিশন দিয়ে চালু রাখলে অ্যাপটি ব্যাকগ্রাউন্ডে (এবং ফোন রিস্টার্ট হওয়ার পরও) সচল থাকে এবং আপনার **Vercel Cloud ওয়েবসাইট** অথবা **লোকাল ওয়েব পোর্টাল** থেকে সম্পূর্ণভাবে পরিচালনা করা যায়।

---

## ✨ মূল ফিচারসমূহ (Key Features)

### ১. 📞 অনলাইন ও অফলাইন কল রেকর্ডিং + অটো সিঙ্ক
- ফোনের কল স্টেট শনাক্ত করে **অফলাইন (সেলুলার)** এবং **অনলাইন (VoIP)** কল রেকর্ডিং সাপোর্ট।
- রেকর্ডিং লোকাল **Room Database**-এ সংরক্ষিত থাকে এবং কল শেষ হওয়ার সাথে সাথেই ওয়েবসাইটে অটো-আপলোড হয়; ইন্টারনেট না থাকলে অফলাইন কিউ থেকে পরে স্বয়ংক্রিয়ভাবে সিঙ্ক হয়।
- ওয়েবসাইট থেকে সরাসরি `.m4a` অডিও শোনা, সার্চ করা ও ডাউনলোড করা যায়।

### ২. 🖥️ WebRTC লাইভ স্ক্রিন মনিটর ও রিমোট কন্ট্রোল
- `MediaProjection` + **WebRTC** দিয়ে কম ল্যাটেন্সিতে ফোনের স্ক্রিন সরাসরি ব্রাউজারে লাইভ দেখা যায়।
- **Accessibility Service** + WebRTC `DataChannel` ব্যবহার করে ওয়েব ব্রাউজার থেকেই ফোনে সরাসরি **Tap, Long-Press, Swipe, Scroll, Back, Home, Recents** কন্ট্রোল করা যায়।

### ৩. 📷 WebRTC রিমোট ক্যামেরা স্টুডিও
- ওয়েবসাইট থেকে ফোনের **সামনে ও পেছনের (Front/Back)** ক্যামেরা চালু ও সুইচ করা যায়।
- রিয়েল-টাইম **Flashlight / Torch** টগল এবং ক্যামেরার সাথে লাইভ মাইক অডিও স্ট্রিমিং সাপোর্ট।

### ৪. 🎙️ টু-ওয়ে রিমোট মাইক্রোফোন এক্সচেঞ্জ (Two-Way Intercom)
- ফোনের মাইক্রোফোনের অডিও লাইভ শোনা এবং ব্রাউজারের মাইক থেকে সরাসরি ফোনের স্পিকারফোনে কথা বলা (**Talk to Phone**)।
- ওয়েব কনসোলে **রিয়েল-টাইম অডিও ওয়েভফর্ম ভিজ্যুয়ালাইজার**, ফোন মাইক মিউট, স্পিকারফোন টগল এবং ব্রাউজারে `.webm` অডিও ক্লিপ রেকর্ডিং সুবিধা।

### ৫. 📱 মাল্টিপল ডিভাইস সাপোর্ট (Multi-Device Fleet)
- একই জিমেইল ও পাসওয়ার্ড অ্যাকাউন্টের অধীনে **একাধিক অ্যান্ড্রয়েড ফোন** QR স্ক্যান করে একসাথে যুক্ত করা যায়।
- প্রতিটি ফোনের নিজস্ব ইউনিক `deviceId` ও কাস্টম নাম (`deviceName`) থাকে।
- ওয়েবসাইটের উপরের **Device Switcher** বা **Fleet Manager** থেকে মুহূর্তেই যেকোনো ফোন বেছে নিয়ে আলাদাভাবে স্ক্রিন, ক্যামেরা, মাইক এক্সচেঞ্জ, কন্ট্রোল ও ডিভাইস-ট্যাগড কল রেকর্ডিং পরিচালনা করা যায়।

### ৬. 🔒 অলওয়েজ-অন সার্ভিস ও QR পেয়ারিং
- `WebPortalService` ফোরগ্রাউন্ড সার্ভিস হিসেবে চালু থাকে — রিসেন্ট অ্যাপ থেকে অ্যাপ কেটে দিলেও বা `BootCompletedReceiver`-এর মাধ্যমে ডিভাইস রিবুট হলেও ব্যাকগ্রাউন্ডে কানেকশন সচল থাকে।
- ওয়েবসাইটে জিমেইল + পাসওয়ার্ড দিয়ে **নতুন একাউন্ট তৈরি (Sign Up)** বা **লগইন** করে ডিসপ্লে হওয়া **QR কোড** মোবাইলের DroidLink অ্যাপ দিয়ে স্ক্যান করলেই তাৎক্ষণিক পেয়ারিং সম্পন্ন হয়।

---

## 🏗️ প্রজেক্ট স্ট্রাকচার (Architecture & Folders)

| অংশ | বিবরণ |
|---|---|
| `app/` | Kotlin + Jetpack Compose (Material 3) অ্যান্ড্রয়েড অ্যাপ (`CallRecorderService`, `RemoteCameraService`, `ScreenMonitorService`, `RemoteMicService`, `WebPortalService`, `RemoteControlAccessibilityService`, WebRTC Peer/Signaling ও Room Database) |
| `vercel-web/` | Vercel Serverless API (`api/auth.js`, `api/device.js`, `api/control.js`, `api/recordings.js`) ও ডার্ক-থিম WebRTC ওয়েব কনসোল (`public/index.html`) |
| `.github/workflows/` | GitHub Actions অটোমেটেড CI (`android-ci.yml`) ও APK রিলিজ পাইপলাইন (`release-apk.yml`) |
| `scripts/` | স্থায়ী রিলিজ সাইনিং কীস্টোর তৈরির হেল্পার স্ক্রিপ্ট (`generate-release-keystore.sh`) |

---

## 🚀 দ্রুত শুরু করার নিয়ম (Quick Start)

### ধাপ ১: Vercel ওয়েব কনসোল হোস্ট করুন
১. এই রিপোজিটরি GitHub-এ পুশ করে [Vercel](https://vercel.com)-এ **Add New Project** ক্লিক করুন।  
২. **Root Directory** হিসেবে `vercel-web` সিলেক্ট করে **Deploy** করুন।  
৩. *(সুপারিশকৃত)* প্রজেক্টের **Environment Variables / Storage**-এ নিচের ভেরিয়েবলগুলো যোগ করুন (যাতে সব সার্ভারলেস ইনস্ট্যান্সে একাউন্ট, ফ্লিট ডিভাইস ও রেকর্ডিং স্থায়ীভাবে সেভ থাকে):
   - `KV_REST_API_URL` এবং `KV_REST_API_TOKEN` (Upstash Redis / Vercel KV থেকে)
   - `SESSION_SECRET` (যেকোনো শক্তিশালী র‍্যান্ডম স্ট্রিং)

> বিস্তারিত গাইড দেখুন: [`vercel-web/README.md`](vercel-web/README.md)

### ধাপ ২: মোবাইল অ্যাপ ইনস্টল ও কানেক্ট করুন
১. রিপোজিটরির [**Releases**](../../releases) পেজ থেকে সর্বশেষ `DroidLink-v...-release.apk` ডাউনলোড করে অ্যান্ড্রয়েড ফোনে ইনস্টল করুন।  
২. অ্যাপ ওপেন করে প্রয়োজনীয় পারমিশন দিন (**Camera, Microphone, Phone State, Notifications, Accessibility Service** এবং স্ক্রিন কাস্টিং কনসেন্ট)।  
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

- **Requirements:** Android Studio / JDK 21 / Android SDK 36 (minSdk 24, targetSdk 36)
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

DroidLink-এ সব রিমোট অ্যাক্সেস ইউজারের স্পষ্ট অনুমতি ও ফোরগ্রাউন্ড নোটিফিকেশনের মাধ্যমে পরিচালিত হয়:
- `CAMERA` & `RECORD_AUDIO` — রিমোট ক্যামেরা ও টু-ওয়ে মাইক্রোফোন এক্সচেঞ্জের জন্য
- `FOREGROUND_SERVICE_*` & `RECEIVE_BOOT_COMPLETED` — নিরবচ্ছিন্ন ব্যাকগ্রাউন্ড হোস্ট ও রিবুট রিকভারির জন্য
- `BIND_ACCESSIBILITY_SERVICE` — ইউজার-অনুমোদিত রিমোট স্ক্রিন ট্যাপ ও সোয়াইপ কন্ট্রোলের জন্য
- `READ_PHONE_STATE` — কল শুরু/শেষ শনাক্ত করে রেকর্ডিং ও সিঙ্ক করার জন্য
