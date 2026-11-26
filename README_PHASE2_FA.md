# شیک — تحویل فاز ۲

این پروژه ادامه مستقیم فاز ۱ است و فایل‌های فاز ۱ (لوگو، فونت، تم و RTL/LTR) حفظ شده‌اند.

## نسخه اندروید
- `minSdk = 33` — نصب فقط روی Android 13 و بالاتر
- `compileSdk = 34`
- `targetSdk = 34`
- Kotlin `2.0.21`
- Android Gradle Plugin `8.6.1`
- Jetpack Compose BOM `2024.10.00`

> تغییر درخواستی: حداقل نسخه از API 24 به API 33 تغییر کرد. Compile/Target SDK برابر 34 مطابق مشخصات اولیه پروژه حفظ شده‌اند.

## قابلیت‌های پیاده‌سازی‌شده در فاز ۲

### ۱. ذخیره‌سازی پروفایل
مسیر: `data/UserPreferencesRepository.kt`
- نام کاربری
- رمز اتصال
- URI تصویر پروفایل
- شناسه آواتار داخلی
- زبان `fa` یا `en`
- وضعیت پایان آموزش اولیه

رمز اتصال به‌صورت متن ساده در Preferences DataStore قرار نمی‌گیرد؛ با AES-GCM رمز می‌شود و کلید AES در Android Keystore نگهداری می‌شود. DataStore فقط متن رمز‌شده را ذخیره می‌کند. برای QR/اتصال شبکه، رمز اتصال باید حداقل ۸ نویسه داشته باشد؛ رمزهای قدیمی کوتاه‌تر باید در تنظیمات تغییر کنند.

### ۲. مدیریت دسترسی‌ها
مسیر: `onboarding/PermissionsScreen.kt`
- دسترسی دستگاه‌های نزدیک برای Wi-Fi
- تصاویر، ویدئوها و فایل صوتی
- دسترسی انتخابی رسانه در Android 14
- دوربین
- مخاطبین
- دسترسی ویژه مدیریت همه فایل‌ها از صفحه تنظیمات سیستم
- اعلان‌ها برای وضعیت انتقال در نسخه‌های جدید Android

دسترسی‌ها جداگانه درخواست می‌شوند؛ ردکردن دسترسی‌های اختیاری مانع ورود به برنامه نیست. «مدیریت همه فایل‌ها» مجوز Runtime معمولی نیست و به صفحه تنظیمات ویژه سیستم هدایت می‌شود. در فاز فایل‌گزین، MediaStore و Storage Access Framework باید تا حد امکان جایگزین این دسترسی شوند.

### ۳. پروفایل و تنظیمات
مسیرها:
- `profile/ProfileSetupScreen.kt`
- `profile/EditProfileDialog.kt`
- `profile/ProfileAvatar.kt`

امکانات:
- انتخاب تصویر با Android Photo Picker از طریق `PickVisualMedia`
- چهار آواتار برداری داخلی با Compose Canvas
- ویرایش نام کاربری
- تنظیم/تغییر رمز اتصال
- تغییر زبان فارسی و انگلیسی
- نمایش تصویر با Coil

### ۴. آموزش سه‌مرحله‌ای
مسیر: `onboarding/TutorialScreen.kt`
- انتخاب و ارسال فایل
- اتصال با QR
- تأیید رمز و انتقال

صفحات با `HorizontalPager` و تصویرسازی‌های Canvas ساخته شده‌اند.

### ۵. اتصال جریان راه‌اندازی
مسیر: `onboarding/OnboardingNavGraph.kt`
- دسترسی‌ها ← پروفایل ← آموزش ← صفحه خانه
- انتقال بین مراحل با spring animation
- بازیابی پروفایل از DataStore
- ثبت پایان آموزش در DataStore

صفحه `ShikHomePlaceholder.kt` موقت است و در فاز ۳ با Home Screen نهایی جایگزین خواهد شد. ویرایش پروفایل از همین صفحه موقت قابل دسترسی است.

## وابستگی‌های اضافه‌شده
- `androidx.datastore:datastore-preferences:1.1.1`
- `io.coil-kt:coil-compose:2.7.0`

## اجرای پروژه
1. پوشه `Shik` را در Android Studio باز کن.
2. مطمئن شو JDK 17 و Android SDK Platform 34 نصب است.
3. Gradle Sync را اجرا کن.
4. یک شبیه‌ساز یا گوشی با Android 13 یا بالاتر انتخاب کن.
5. از منوی Run برنامه را اجرا کن.

## ملاحظات مهم حریم خصوصی و انتشار
- دسترسی مخاطبین، دوربین و فایل‌ها باید فقط در لحظه استفاده از قابلیت مربوط و پس از توضیح روشن درخواست شود.
- برای عکس پروفایل از Photo Picker استفاده شده تا دسترسی گسترده به تصاویر لازم نباشد.
- `MANAGE_EXTERNAL_STORAGE` دسترسی بسیار گسترده‌ای است؛ Google Play فقط برای موارد واجد شرایط و پس از ارائه اظهارنامه/تأیید آن را می‌پذیرد. قبل از انتشار باید بررسی شود که آیا کاربرد اصلی Shik واجد شرایط است یا نه.
- این فاز فقط UX مدیریت مجوزها را فراهم می‌کند؛ خواندن/نوشتن مخاطبین و انتقال فایل در فازهای بعدی پیاده‌سازی می‌شوند.
- مجوزهای Foreground Service در Manifest وجود دارند، اما عنصر Service تا زمان افزودن کلاس اجرایی در فاز ۶ ثبت نمی‌شود.

## ساختار افزوده‌شده
```text
app/src/main/java/com/shik/app/
├── MainActivity.kt
├── data/
│   └── UserPreferencesRepository.kt
├── security/
│   └── ConnectionSecretCipher.kt
├── onboarding/
│   ├── PermissionsScreen.kt
│   ├── TutorialScreen.kt
│   ├── OnboardingNavGraph.kt
│   └── ShikHomePlaceholder.kt
├── profile/
│   ├── ProfileAvatar.kt
│   ├── ProfileSetupScreen.kt
│   └── EditProfileDialog.kt
└── ui/
    ├── locale/ShikLocale.kt
    └── theme/{Color.kt,Type.kt,Theme.kt,GlassModifier.kt}
```

## وضعیت تحویل
- فاز ۱ حفظ و به `minSdk 33` اصلاح شده است.
- فایل‌های فاز ۲ اضافه شده‌اند.
- کامپایل واقعی در این محیط انجام نشده، چون Gradle و Android SDK نصب نیستند. بنابراین قبل از توسعه فاز ۳، پروژه باید در Android Studio با SDK 34 Sync و Build شود و هر خطای وابستگی/کامپایل احتمالی برطرف گردد.

