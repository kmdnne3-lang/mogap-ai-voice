# MOGAP AI VOICE

اپلیکیشن اندروید (Kotlin + Jetpack Compose + Material 3) برای تبدیل رایگان متن فارسی و انگلیسی به صدای طبیعی — بدون نیاز به ثبت‌نام، بدون محدودیت و با دانلود مستقیم فایل صوتی.

## امکانات اصلی
- **بدون ورود و کاملاً رایگان:** ورود مستقیم به استودیو بدون حساب کاربری یا اشتراک.
- **دو موتور واقعی TTS:**
  1. **Gemini AI TTS (پیش‌فرض):** خروجی طبیعی ۲۴ کیلوهرتز (`.wav`) از طریق Firebase AI Logic (بدون نیاز به قرار دادن کلید API در کد).
  2. **موتور داخلی دستگاه (آفلاین و نامحدود):** تولید واقعی فایل `.wav` با `TextToSpeech.synthesizeToFile` روی خود گوشی بدون هیچ محدودیت سهمیه یا اینترنت.
- **تنظیمات کامل صدا:** ۶ سبک گویندگی، ۴ لحن، سرعت، زیر و بمی، بلندی صدا، مکث بین جملات و تقسیم هوشمند متن‌های طولانی.
- **پخش و دانلود محلی:** پلیر موج‌نما با نوار پیشرفت، خروجی بی‌اتلاف **WAV** و خروجی فشرده واقعی **M4A (AAC)**، اشتراک‌گذاری و آرشیو محلی.
- **دوزبانه و واکنش‌گرا:** رابط کاربری فارسی (RTL) و انگلیسی (LTR) با تم تاریک و روشن.

---

## ساخت و اجرا از طریق گیت‌هاب (GitHub Actions)

با هر `push` روی شاخه `main` / `master` یا اجرای دستی از تب **Actions**:
1. فایل `debug.keystore` به‌صورت خودکار از `debug.keystore.base64` بازیابی می‌شود.
2. تست‌های واحد اجرا می‌شوند.
3. فایل نصبی **`MogapAIVoice-debug-apk`** ساخته شده و در بخش **Artifacts** قابل دانلود است.

### ساخت نسخه Release امضاشده (توصیه‌شده برای کارکرد کامل Gemini AI روی گوشی)
در تنظیمات ریپازیتوری گیت‌هاب (**Settings → Secrets and variables → Actions**) این ۳ مقدار را اضافه کنید:
- `RELEASE_KEYSTORE_BASE64` (محتوای Base64 فایل `.jks` با نام کلید `upload`)
- `STORE_PASSWORD`
- `KEY_PASSWORD`

سپس Workflow نسخه **`MogapAIVoice-release-apk`** را هم تولید می‌کند که به‌صورت خودکار از **reCAPTCHA App Check** استفاده می‌کند.

---

## اجرای محلی در Android Studio

۱. مخزن را Clone کنید:
```bash
git clone <YOUR_REPO_URL>
cd <REPO_DIR>
```
۲. قبل از اولین Build، فایل `debug.keystore` را بازیابی کنید:
```bash
# Linux / macOS
base64 -d debug.keystore.base64 > debug.keystore

# Windows (PowerShell)
[IO.File]::WriteAllBytes("debug.keystore", [Convert]::FromBase64String((Get-Content debug.keystore.base64 -Raw)))
```
۳. پروژه را در Android Studio باز کنید و اجرا کنید یا با ترمینال بسازید:
```bash
chmod +x gradlew
./gradlew :app:assembleDebug
```

## نکته مهم درباره کارکرد Gemini AI در نسخه‌های Debug خارج از AI Studio
- فایل‌های `app/google-services.json` و `app/src/main/res/values/firebase_applet_config.xml` داخل پروژه هستند و برای کارکرد **Firebase AI Logic** ضروری‌اند.
- در نسخه **Release**، اعتبارسنجی App Check از طریق `recaptcha_site_key` به‌صورت خودکار انجام می‌شود.
- در نسخه **Debug** روی گوشی یا امولاتور، Firebase یک **Debug Token** در Logcat چاپ می‌کند:
  1. در Logcat عبارت `DebugAppCheckProvider` یا `Enter this debug secret` را جستجو کنید.
  2. آن توکن را در **Firebase Console → App Check → Manage debug tokens** ثبت کنید تا درخواست‌های Gemini AI بدون خطای ۴۰۳ کار کنند.
- اگر روی دستگاه اینترنت قطع باشد یا سهمیه رایگان لحظه‌ای Gemini تمام شده باشد، می‌توانید با یک لمس از **موتور داخلی و آفلاین دستگاه** استفاده کنید (برای فارسی کافی است بسته زبان فارسی در Google Speech Services گوشی نصب باشد).

---

## English Quick Start

- **Zero-login, free, unlimited-fallback Android TTS app** built with Kotlin, Jetpack Compose, and Material 3.
- **Engines:** Real 24kHz WAV via Firebase AI Logic (`gemini-3.1-flash-tts-preview`) + unlimited offline local synthesis via Android `TextToSpeech.synthesizeToFile`.
- **CI/CD Ready:** `.github/workflows/build-android.yml` restores `debug.keystore` from `debug.keystore.base64`, runs unit tests, builds `app-debug.apk`, and optionally builds a signed `app-release.apk` when `RELEASE_KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` secrets are configured.
- **App Check Note:** Release builds automatically use `RecaptchaAppCheckProviderFactory` via `firebase_applet_config.xml`. For local Debug builds, register the Logcat App Check debug secret in Firebase Console (or switch directly to the built-in Device Offline TTS engine inside the app).
