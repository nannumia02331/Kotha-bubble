# GitHub Actions দিয়ে APK / AAB তৈরি ও আপডেট গাইড (Uninstall না করেই!)

আগের অ্যাপ **uninstall না করেই** প্রতিবার নতুন ভার্সন ইনস্টল (update) করতে হলে Android-এর ৩টি নিয়ম অবশ্যই মেনে চলতে হবে:

1. **একই Signing Key (Keystore)** প্রতিবার ব্যবহার করতে হবে।
2. **একই `applicationId`** রাখতে হবে (`com.aistudio.kothabubble.vqnrtx` — পরিবর্তন করবেন না)।
3. **নতুন `versionCode`** আগেরটির চেয়ে বড় হতে হবে (এই workflow স্বয়ংক্রিয়ভাবে `github.run_number` ব্যবহার করে এটি বাড়িয়ে নেয়)।

---

## ধাপ ১: একবারের জন্য স্থায়ী Keystore তৈরি করুন

আপনার কম্পিউটার বা টার্মিনালে নিচের কমান্ড চালিয়ে একটি স্থায়ী `my-upload-key.jks` ফাইল তৈরি করুন (খেয়াল রাখুন: alias অবশ্যই **`upload`** হতে হবে, কারণ `app/build.gradle.kts`-এ `keyAlias = "upload"` সেট করা আছে):

```bash
keytool -genkeypair -v \
  -keystore my-upload-key.jks \
  -storetype PKCS12 \
  -alias upload \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

> **গুরুত্বপূর্ণ:** এই `my-upload-key.jks` ফাইল এবং পাসওয়ার্ড সবসময় নিরাপদ জায়গায় ব্যাকআপ রাখুন। এটি হারিয়ে গেলে ভবিষ্যতে পুরোনো অ্যাপ uninstall না করে আপডেট দেওয়া যাবে না।

এরপর ফাইলটিকে Base64 টেক্সটে রূপান্তর করুন:

- **Linux / macOS:**
  ```bash
  base64 -w 0 my-upload-key.jks > keystore.txt
  # macOS-এ: base64 -i my-upload-key.jks | tr -d '\n' > keystore.txt
  ```
- **Windows PowerShell:**
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks")) | Set-Content keystore.txt
  ```

---

## ধাপ ২: GitHub Repository Secrets সেট করুন

GitHub রিপোজিটরিতে যান: **Settings → Secrets and variables → Actions → New repository secret**

নিচের ৩টি Secret যোগ করুন (কখনোই `.jks` ফাইল বা পাসওয়ার্ড কোডে commit করবেন না):

| Secret Name | Value |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | `keystore.txt` এর পুরো এক-লাইনের টেক্সট |
| `STORE_PASSWORD` | Keystore তৈরির সময় দেওয়া Store Password |
| `KEY_PASSWORD` | Keystore তৈরির সময় দেওয়া Key Password |

*(ঐচ্ছিক)* **Debug build** ও যদি uninstall ছাড়া আপডেট করতে চান, তাহলে আপনার `debug.keystore`-কে Base64 করে `DEBUG_KEYSTORE_BASE64` নামে Secret হিসেবে রাখুন।

---

## ধাপ ৩: GitHub-এ অ্যাপ বিল্ড করুন

1. AI Studio-তে **GitHub** বাটনে ক্লিক করে কোডটি আপনার GitHub রিপোজিটরিতে push/sync করুন।
2. GitHub-এর **Actions** ট্যাবে যান → **Build Android APK & AAB** সিলেক্ট করুন।
3. **Run workflow** ক্লিক করে `release` বেছে নিন (অথবা সরাসরি `main` ব্রাঞ্চে push করলেই স্বয়ংক্রিয়ভাবে বিল্ড চালু হবে)।
4. বিল্ড শেষ হলে **Artifacts** অংশ থেকে **`kotha-bubble-release-artifacts`** ডাউনলোড করুন (ভেতরে `.apk` ও Play Store-এর জন্য `.aab` দুটিই থাকবে)।
5. **`v1.1.0`** এর মতো tag push করলে GitHub **Releases** পেজে স্বয়ংক্রিয়ভাবে APK ও AAB যুক্ত হয়ে যাবে।

> **টিপস:** প্রথমবার কোনো নতুন Release Key দিয়ে ইনস্টল করার সময় যদি আগে অন্য কোনো key-এর (যেমন AI Studio debug build) অ্যাপ ফোনে থাকে, শুধু **সেই একবার** আগেরটি uninstall করে নতুন Release APK ইনস্টল করতে হবে। এরপর থেকে প্রতিবার একই Keystore দিয়ে বিল্ড হওয়ায় আর কখনো uninstall করতে হবে না!

---

## কেন এখনো Uninstall করতে হতে পারে? (দ্রুত সমাধান)

- **Debug ও Release APK মিশিয়ে ফেলবেন না:** সবসময় একই ধরনের বিল্ড ব্যবহার করুন (হয় সবসময় `debug.keystore.base64` দিয়ে তৈরি Debug APK, না হয় সবসময় `RELEASE_KEYSTORE_BASE64` দিয়ে তৈরি Release APK)।
- **`debug.keystore.base64` রিপোজিটরিতে আছে কি না দেখুন:** এটি না থাকলে প্রতিবার আলাদা র‍্যান্ডম Key তৈরি হলে আপডেট হয় না — এখন workflow এটি না পেলে স্পষ্ট Error দেখাবে এবং প্রতিটি বিল্ডের `SHA-256` ও `versionCode` Summary-তে প্রিন্ট করবে।
- **AI Studio বনাম GitHub APK:** GitHub Actions-এর `versionCode` বেশি হওয়ায় (যেমন `12+`), এরপর AI Studio থেকে সরাসরি কম `versionCode`-এর APK ইনস্টল করতে গেলে Android ব্লক করে। সবসময় GitHub থেকে ধারাবাহিকভাবে আপডেট ইনস্টল করুন।

