# هوشیار (AAI) — نسخهٔ 0.17.1

دستیار اندرویدیِ محلی با مدل GGUF اختیاری، جستجوی وب، انبار دانش SQLite و بازیابی RAG. نسخهٔ فعلی شامل اتصال اختیاری به دیتاست RAG در Hugging Face و دو APK جداگانه برای معماری‌های ARM است.

[![Android CI](https://github.com/alisport1384/AAI/actions/workflows/android.yml/badge.svg)](https://github.com/alisport1384/AAI/actions/workflows/android.yml)

## دانلود APK

### انتشار فعلی

- [APK — ARM64 (`arm64-v8a`)](https://github.com/alisport1384/AAI/releases/download/v0.17.1/Hushyar-0.17.1-arm64-v8a-debug.apk)
- [APK — ARMv7 32-bit (`armeabi-v7a`)](https://github.com/alisport1384/AAI/releases/download/v0.17.1/Hushyar-0.17.1-armeabi-v7a-debug.apk)
- [SHA-256 فایل‌ها](https://github.com/alisport1384/AAI/releases/download/v0.17.1/SHA256SUMS.txt)
- [صفحهٔ انتشار v0.17.1](https://github.com/alisport1384/AAI/releases/tag/v0.17.1)

این APKها **Debug-signed** هستند، نه نسخهٔ انتشارِ امضاشده با کلید رسمی. برای نصب، APK متناسب با پردازندهٔ گوشی را بگیر. مدل زبانی داخل APK نیست و در صورت نیاز جداگانه از داخل برنامه دریافت می‌شود.

### بیلدهای بعدی در GitHub Actions

در [Android CI](https://github.com/alisport1384/AAI/actions/workflows/android.yml)، آخرین اجرای موفق را باز کن و از بخش **Artifacts** یکی را جداگانه دانلود کن:

- `Hushyar-<version>-arm64-v8a`
- `Hushyar-<version>-armeabi-v7a`
- `Hushyar-<version>-checksums`

هر اجرا دو معماری را مستقل می‌سازد و قبل از انتشار، ABI داخل هر APK، وجود کتابخانهٔ native و امضای APK را بررسی می‌کند. اگر سهمیهٔ Artifactهای Actions پر باشد، workflow هر دو APK و فایل checksum را در Draft Release همان نسخه هم نگه می‌دارد.

## امکانات اصلی

- پاسخ‌سازی محلی با شاهد و citation؛ در نبود شاهد، پاسخ حدسی نمی‌سازد.
- مدل GGUF محلی اختیاری؛ دانلود، بررسی SHA-256 و نگهداری در فضای خصوصی اپ.
- جستجوی وب چندموتوره و یادگیری نتیجه‌ها در پایگاه دانش SQLite.
- پایگاه دانش آفلاین IronPin برای آهن‌آلات و تحقیق موضوعی.
- RAG واژگانی روی گوشی؛ چانک‌های دانش در همان انبار محلی جستجو می‌شوند.
- گفت‌وگوهای ماندگار، بک‌آپ/بازیابی، و بک‌اند شخصیِ اختیاری.
- رابط تایپ بهینه‌شده: هنگام بازبودن صفحه‌کلید، نوار تب‌ها و پنل‌های کمکی پنهان می‌شوند؛ فیلدهای URL/توکن چپ‌به‌راست‌اند و صفحه تا فیلد فعال قابل‌پیمایش می‌ماند.

## اتصال دیتاست Hugging Face RAG

1. برنامه را باز کن و به تب **دانش** برو.
2. در بخش **اتصال مستقیم RAG از Hugging Face**، آدرس دیتاست یا `owner/repo` را وارد کن. مقدار پیش‌فرض `AliErfun/aaip` است.
3. این دیتاست پیش‌فرض خصوصی است؛ یک توکن HF با دسترسی **Read** وارد کن و «افزودن RAG به دانش» را بزن. برای دیتاست عمومی، توکن لازم نیست.
4. برنامه فقط فایل‌های `data/rag/**/*.jsonl` را دریافت می‌کند و چانک‌ها را همراه منبع به دانش محلی اضافه می‌کند. واردکردن دوباره امن است و دادهٔ قبلی پاک نمی‌شود.
5. توکن با Android Keystore روی همان دستگاه رمز می‌شود؛ در APK، مخزن، لاگ یا بک‌آپ برنامه قرار نمی‌گیرد. با ذخیرهٔ اتصال، همگام‌سازی دوره‌ای نیز فعال می‌شود؛ پاک‌کردن توکن، همگام‌سازی خودکار دیتاست خصوصی را متوقف می‌کند.

## ساخت و آزمون

نیازمندی‌ها: JDK 17، Gradle 8.9 و Android SDK 35.

```bash
gradle testDebugUnitTest

gradle -PciAbi=armeabi-v7a :app:assembleDebug
gradle -PciAbi=arm64-v8a :app:assembleDebug
```

CI علاوه بر آزمون‌ها، دو APK را جداگانه می‌سازد و بررسی می‌کند هر فایل فقط ABI هدف را داشته باشد. خروجی‌ها در `app/build/outputs/apk/debug/` هستند.

## امنیت و حریم خصوصی

- هیچ توکن HF یا Cloudflare داخل سورس یا APK قرار نمی‌گیرد.
- برای دیتاست خصوصی، توکن Read را فقط در تنظیمات خود اپ وارد کن؛ توکن Write لازم نیست.
- جستجوی وب و همگام‌سازی HF فقط در مسیرهای مربوط انجام می‌شوند؛ دادهٔ گفتگو به HF فرستاده نمی‌شود.
- APKهای Debug برای آزمایش‌اند؛ انتشار عمومی نسخهٔ Release نیازمند امضای رسمی پروژه است.
