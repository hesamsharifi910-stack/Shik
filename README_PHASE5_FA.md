# شیک — فاز ۵: QR امن و اتصال Wi‑Fi محلی

## وضعیت
کدنویسی فاز ۵ تکمیل شده است. این مرحله شبکه محلی و اتصال Wi‑Fi بین دو گوشی را فراهم می‌کند؛ انتقال واقعی فایل و احراز هویت نشست TCP در فاز ۶ ساخته می‌شوند. Build واقعی و تست دو دستگاه هنوز باید روی Android Studio/Termux و گوشی‌های واقعی انجام شود.

## فایل‌های این فاز
- `connection/ShikConnectionPayload.kt`: مدل نسخه‌دار SSID، گذرواژه Wi‑Fi، IPv4 خصوصی گیرنده، پورت، نام کاربری گیرنده، زمان صدور و nonce تصادفی ۱۹۲ بیتی.
- `connection/CryptoUtils.kt`: مشتق‌سازی کلید از رمز اتصال با PBKDF2-HMAC-SHA256 و ۳۱۰٬۰۰۰ تکرار؛ رمزگذاری احرازاصالت‌شده AES-256-GCM با AAD نسخه‌دار.
- `connection/QrCodeGenerator.kt`: تولید QR با ZXing، اندازه ۹۰۰ پیکسل و رنگ‌بندی آبی تیره/سفید.
- `connection/QrReplayGuard.kt`: جلوگیری از استفاده دوباره از nonceهای پذیرفته‌شده در همان فرایند برنامه.
- `connection/CameraQrScannerScreen.kt`: پیش‌نمایش CameraX و تشخیص QR با ML Kit؛ اسکن فقط روی قالب QR انجام می‌شود.
- `connection/ReceiverWaitScreen.kt`: درخواست Nearby Wi‑Fi در زمان نیاز، راه‌اندازی LocalOnlyHotspot، نمایش آواتار/نام گیرنده، QR و شمارش معکوس ۱۸۰ ثانیه.
- `connection/ShikNetworkManager.kt`: ایجاد/آزادسازی LocalOnlyHotspot، تشخیص IPv4 خصوصی تازه‌اختصاص‌یافته، تشخیص WPA2/WPA3 از پیکربندی SoftAP، اتصال متناسب با security mode توسط WifiNetworkSpecifier، timeout، callbackهای تک‌مرحله‌ای و bind کردن process به شبکه محلی.
- `connection/ConnectionReadyScreen.kt`: نمایش وضعیت اتصال Wi‑Fi و فایل‌های انتخاب‌شده؛ به‌روشنی توضیح می‌دهد که ارتباط برنامه‌به‌برنامه و انتقال فایل در فاز ۶ تأیید می‌شود.
- `MainActivity.kt`: اتصال مسیر انتخاب محتوا ← اسکن QR ← ورود رمز ← رمزگشایی پس‌زمینه ← مجوز Nearby در صورت نیاز ← درخواست اتصال Wi‑Fi ← صفحه وضعیت اتصال.

## مدل امنیتی QR
1. رمز اتصال کاربر حداقل ۸ نویسه است؛ عبارت عبور طولانی و غیرقابل‌حدس توصیه می‌شود. PIN عددی کوتاه برای مشتق‌سازی کلید مناسب نیست.
2. کلید AES با PBKDF2-HMAC-SHA256، salt تصادفی ۱۶ بایتی و ۳۱۰٬۰۰۰ تکرار مشتق می‌شود.
3. داده با AES-256-GCM و IV تصادفی ۱۲ بایتی رمز می‌شود. رمز اتصال داخل JSON یا QR قرار نمی‌گیرد؛ فقط برای مشتق‌سازی کلید استفاده می‌شود.
4. Payload شامل زمان صدور، نسخه، نوع امنیت Wi‑Fi و nonce تصادفی ۲۴ بایتی است. زمان اعتبار حداکثر ۱۸۰ ثانیه و اختلاف ساعت آینده حداکثر ۳۰ ثانیه است. تازگی QR قبل از درخواست اتصال و پس از برقراری Wi‑Fi دوباره بررسی می‌شود.
5. `QrReplayGuard` nonce پذیرفته‌شده را تا ۱۰ دقیقه در حافظه همان اجرای برنامه نگه می‌دارد. این محافظت محلی و process-local است؛ جلوگیری قطعی از replay در سمت گیرنده نیازمند handshake یک‌بارمصرف سمت TCP server در فاز ۶ است.
6. رمز و آرایه‌های بایت موقت تا حد امکان پاک می‌شوند. عملیات PBKDF2 و تولید QR روی dispatcher پس‌زمینه انجام می‌شود.
7. Payload فقط IPv4 خصوصی RFC1918 را می‌پذیرد؛ host یا IP عمومی مجاز نیست.

## جریان گوشی گیرنده
1. Shik را باز می‌کند و Receive را می‌زند.
2. در صورت نیاز مجوز `NEARBY_WIFI_DEVICES` را می‌دهد.
3. برنامه LocalOnlyHotspot را راه‌اندازی می‌کند و SSID/گذرواژه را از `LocalOnlyHotspotReservation.softApConfiguration` می‌خواند.
4. چون API عمومی رزرو هات‌اسپات gateway را مستقیماً ارائه نمی‌کند، برنامه آدرس‌های IPv4 خصوصی interfaceها را پیش و پس از شروع hotspot مقایسه می‌کند. فقط آدرس تازه و قابل تشخیص پذیرفته می‌شود؛ در حالت مبهم، QR تولید نمی‌شود.
5. QR رمز‌شده تا ۱۸۰ ثانیه نمایش داده می‌شود. با پایان اعتبار، رزرو hotspot بسته می‌شود.

## جریان گوشی فرستنده
1. Send را می‌زند و فایل‌ها را در انتخاب‌گر داخلی Shik مشخص می‌کند.
2. اجازه Camera را در صورت نیاز می‌دهد و QR را اسکن می‌کند.
3. رمز اتصال تنظیم‌شده روی گوشی گیرنده را وارد می‌کند.
4. رمزگشایی و PBKDF2 در background اجرا می‌شود.
5. در صورت نیاز مجوز `NEARBY_WIFI_DEVICES` درخواست می‌شود.
6. برنامه با `WifiNetworkSpecifier` درخواست اتصال به SSID گیرنده را ثبت می‌کند. Android ممکن است پنجره تأیید سیستمی نشان دهد؛ کاربر باید اتصال را بپذیرد.
7. پس از `onAvailable`، برنامه process خود را با `bindProcessToNetwork` به شبکه Wi‑Fi محلی bind می‌کند.
8. صفحه وضعیت Wi‑Fi نمایش داده می‌شود. این مرحله هنوز ثابت نمی‌کند که TCP server شیک روی گوشی مقابل در حال پاسخ‌گویی است؛ این بررسی در فاز ۶ با handshake انجام می‌شود.

## مجوزهای مرتبط
- `CHANGE_WIFI_STATE`
- `CHANGE_NETWORK_STATE`
- `ACCESS_WIFI_STATE`
- `ACCESS_NETWORK_STATE`
- `NEARBY_WIFI_DEVICES` با `neverForLocation`
- `CAMERA`
- `INTERNET` برای socketهای فاز ۶

در مسیر فعلی Wi‑Fi به مجوز Location یا Bluetooth نیاز نیست؛ این مجوزها از Manifest و مسیر فعلی onboarding حذف شده‌اند.

## محدودیت‌های واقعی پلتفرم
- LocalOnlyHotspot شبکه‌ای محلی و بدون اینترنت می‌سازد. پیاده‌سازی عمومی آن gateway IPv4 را مستقیماً در reservation قرار نمی‌دهد؛ کشف interface وابسته به سازنده است و روی گوشی‌های واقعی باید تست شود.
- اگر گوشی چند interface تازه با IPv4 خصوصی ایجاد کند و تشخیص دقیق ممکن نباشد، برنامه fail-closed می‌کند و QR نمی‌سازد. این رفتار عمدی است تا IP اشتباه منتشر نشود.
- درخواست WifiNetworkSpecifier تحت کنترل Android است و ممکن است به تأیید کاربر نیاز داشته باشد. دستگاه باید قابلیت اتصال محلی/هم‌زمان پشتیبانی کند.
- پورت پیش‌فرض `45872` فقط در Payload رزرو شده است؛ TCP listener در این فاز وجود ندارد.
- QR nonce در همین اجرای فرستنده محافظت می‌شود؛ cache با راه‌اندازی مجدد فرایند پاک می‌شود. کنترل authoritative یک‌بارمصرف در گیرنده در فاز ۶ تکمیل می‌شود.

## Build در Termux
در ریشه پروژه اسکریپت `build-termux.sh` وجود دارد. پیش‌نیازها:
- JDK 17 یا جدیدتر (اسکریپت نسخه Java را کنترل می‌کند)
- Gradle 8.7 یا جدیدتر
- Android SDK Platform 34 (`$ANDROID_HOME/platforms/android-34/android.jar`)

فرمان:
```bash
bash build-termux.sh
```

اگر AAPT2 سیستم Termux لازم است:
```bash
export SHIK_AAPT2_OVERRIDE="$PREFIX/bin/aapt2"
bash build-termux.sh
```

خروجی مورد انتظار: `app/build/outputs/apk/debug/app-debug.apk`.

## وضعیت اعتبارسنجی
- XML Manifest و resources باید با XML parser معتبر باشند.
- اسکریپت Shell با `bash -n` بررسی می‌شود.
- اسکن parser نحوی Kotlin انجام می‌شود؛ چون Android SDK و classpath Gradle در محیط کاری حاضر نیست، unresolved referenceهای Android/Compose طبیعی‌اند.
- `assembleDebug` واقعی و تست دو گوشی هنوز انجام نشده‌اند؛ تا قبل از آن نمی‌توان موفقیت کامپایل/اتصال را تأیید کرد.

## قدم بعدی — فاز ۶
ایجاد TCP server/client روی پورت 45872، handshake احراز هویت‌شده و مصرف nonce در سمت گیرنده، سرویس Foreground، انتقال جریانی فایل‌ها، progress/speed/ETA، ذخیره‌سازی و پردازش داده‌های دریافتی.
