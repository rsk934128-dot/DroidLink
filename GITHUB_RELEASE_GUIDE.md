# DroidLink — GitHub APK Release Guide (গিটহাব থেকে APK রিলিজ গাইড)

এই প্রজেক্টে **GitHub Actions** দিয়ে অটোমেটিক ইউনিট টেস্ট, APK বিল্ড এবং **GitHub Releases** পাবলিশ করার সম্পূর্ণ সিস্টেম সেটআপ করা আছে।

---

## ১. প্রজেক্ট GitHub-এ পুশ করুন

AI Studio থেকে **Push to GitHub** অথবা ZIP ডাউনলোড করে আপনার GitHub রিপোজিটরিতে পুশ করুন:

```bash
git init
git add .
git commit -m "Initial DroidLink commit with GitHub APK release workflow"
git branch -M main
git remote add origin https://github.com/<your-username>/<your-repo>.git
git push -u origin main
```

প্রতিবার `main` বা `master` ব্রাঞ্চে পুশ করলে **Android CI Build** অটোমেটিক রান হবে এবং **Actions → Artifacts** থেকে টেস্ট `DroidLink-debug-apk` ডাউনলোড করা যাবে।

---

## ২. স্থায়ী রিলিজ সাইনিং (Optional — কিন্তু আপডেটের জন্য সুপারিশকৃত)

কোনো Secret সেট না করলেও রিলিজ ওয়ার্কফ্লো সফলভাবে চলবে (তখন অস্থায়ী CI কী দিয়ে সাইন হবে)। তবে **ভবিষ্যতে পুরোনো অ্যাপ আনইনস্টল না করেই নতুন APK আপডেট** দিতে চাইলে একবার নিচের ৩টি GitHub Secret সেট করুন:

১. নিজের পিসিতে রিলিজ কীস্টোর তৈরি করুন:
```bash
bash scripts/generate-release-keystore.sh my-upload-key.jks
```
২. GitHub রিপোজিটরিতে যান: **Settings → Secrets and variables → Actions → New repository secret** এবং নিচের ৩টি Secret যোগ করুন:

| Secret Name | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | স্ক্রিপ্ট থেকে পাওয়া Base64 টেক্সট |
| `STORE_PASSWORD` | কীস্টোরের পাসওয়ার্ড |
| `KEY_PASSWORD` | কী পাসওয়ার্ড |
| `GOOGLE_SERVICES_JSON_BASE64` | *(Google Sign-In এর জন্য জরুরি যদি `app/google-services.json` রিপোতে না থাকে)* `base64 -w 0 app/google-services.json` এর আউটপুট |

> ⚠️ `my-upload-key.jks` ফাইলটি `.gitignore`-এ ব্লক করা আছে যাতে কখনো GitHub-এ লিক না হয়। এটি নিরাপদ জায়গায় ব্যাকআপ রাখুন।
> 💡 **Google Sign-In টিপস:** স্থায়ী `ANDROID_KEYSTORE_BASE64` সেট না করেই রিলিজ করলে `release.apk`-এর অস্থায়ী SHA-1 Firebase-এ না থাকায় Google লগইন আটকে যেতে পারে — সেক্ষেত্রে GitHub Releases থেকে **`DroidLink-...-debug.apk`** ইনস্টল করুন (কারণ `debug.keystore`-এর SHA-1 ইতিমধ্যেই Firebase-এ যুক্ত আছে) এবং GitHub Secrets-এ `GOOGLE_SERVICES_JSON_BASE64` অবশ্যই সেট করুন।

---

## ৩. GitHub থেকে APK রিলিজ করার ২টি সহজ উপায়

### উপায় A: GitHub ওয়েবসাইট থেকেই ১ ক্লিকে (সবচেয়ে সহজ)
1. আপনার GitHub রিপোজিটরির **Actions** ট্যাবে যান।
2. বাম দিক থেকে **Release Android APK** সিলেক্ট করুন।
3. **Run workflow** বাটনে ক্লিক করুন:
   - **Version name:** যেমন `1.0.0` (খালি রাখলে অটো ভার্সন হবে)
   - **Release notes:** চাইলে বাংলায় বা ইংরেজিতে রিলিজ নোট লিখুন
4. **Run workflow** চাপুন — ২-৩ মিনিট পর রিপোজিটরির **Releases** সেকশনে APK চলে আসবে!

### উপায় B: ভার্সন ট্যাগ পুশ করে (Terminal থেকে)
```bash
git tag v1.0.0
git push origin v1.0.0
```
`v*` দিয়ে শুরু হওয়া যেকোনো ট্যাগ পুশ করলেই অটোমেটিক বিল্ড হয়ে GitHub Release পাবলিশ হয়ে যাবে।

---

## ৪. রিলিজ থেকে যা যা পাওয়া যাবে
- `DroidLink-vX.X.X-release.apk` — মোবাইলে ইনস্টল করার মূল রিলিজ APK
- `DroidLink-vX.X.X-debug.apk` — ডিবাগ/টেস্টিং APK
- `DroidLink-vX.X.X-sha256.txt` — ফাইল যাচাইয়ের SHA-256 চেকসাম
