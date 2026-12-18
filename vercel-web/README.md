# DroidLink — Vercel Hosting Guide (ভার্সেল হোস্টিং গাইড)

এই ফোল্ডারটি (`vercel-web`) সরাসরি **Vercel**-এ হোস্ট করার জন্য তৈরি করা হয়েছে। এর মাধ্যমে আপনি বিশ্বের যেকোনো জায়গা থেকে ইন্টারনেটের মাধ্যমে আপনার DroidLink মোবাইল ডিভাইসে **WebRTC স্ক্রিন মনিটর, রিমোট ক্যামেরা, রিমোট কন্ট্রোল ও কল রেকর্ডিং** ব্যবহার করতে পারবেন।

## Deploy করার নিয়ম (Vercel)
1. **GitHub দিয়ে Deploy**: আপনার প্রজেক্ট GitHub-এ পুশ করে Vercel Dashboard → **Add New Project** → **Root Directory** হিসেবে `vercel-web` সিলেক্ট করে **Deploy** করুন।
2. **অথবা Vercel CLI দিয়ে**:
   ```bash
   cd vercel-web
   npx vercel --prod
   ```
3. *(প্রস্তাবিত)* Vercel Project Settings → **Storage / Environment Variables**-এ একটি **PostgreSQL / Prisma Postgres** (`DATABASE_URL`, `POSTGRES_URL`, বা `PRISMA_DATABASE_URL`) **অথবা** **Upstash Redis / Vercel KV** ডাটাবেস (`KV_REST_API_URL` ও `KV_REST_API_TOKEN`) কানেক্ট করুন এবং একটি `SESSION_SECRET` সেট করুন, যাতে সব সার্ভারলেস ইনস্ট্যান্সে একাউন্ট ও ডিভাইস সিগন্যালিং স্থায়ীভাবে থাকে।

## মোবাইলের সাথে কানেক্ট করার নিয়ম
1. আপনার Vercel ওয়েবসাইট লিংক (`https://your-app.vercel.app`) ব্রাউজারে খুলুন।
2. জিমেইল ও পাসওয়ার্ড দিয়ে **নতুন একাউন্ট** তৈরি করুন অথবা **লগইন** করুন।
3. স্ক্রিনে থাকা **QR কোডটি** মোবাইলের DroidLink অ্যাপ থেকে **"QR স্ক্যান করে কানেক্ট"** দিয়ে স্ক্যান করুন।
4. স্ক্যান করার সাথে সাথেই মোবাইলটি আপনার Vercel ওয়েবসাইটের সাথে যুক্ত হয়ে যাবে!

## Google Drive কল রেকর্ডিং সেটআপ (`/api/gdrive?action=callback`)
1. Google Cloud Console → **APIs & Services → Library** থেকে **Google Drive API** Enable করুন।
2. **Credentials → Create Credentials → OAuth client ID → Web application** তৈরি করুন:
   - **Authorized JavaScript origins**: `https://<your-app>.vercel.app` (যেমন `https://droidlink-sage.vercel.app`)
   - **Authorized redirect URIs**: `https://<your-app>.vercel.app/api/gdrive?action=callback`
3. **Google Auth Platform → Audience / Test users**-এ আপনার Gmail যুক্ত করুন (যদি App Testing মোডে থাকে)।
4. **Vercel Dashboard → Settings → Environment Variables**-এ `GOOGLE_CLIENT_ID` ও `GOOGLE_CLIENT_SECRET` যোগ করে **Redeploy** করুন।
5. এরপর ওয়েবসাইটের **কল রেকর্ডিং → Google Drive দিয়ে লগইন করুন** বাটনে ক্লিক করুন।
