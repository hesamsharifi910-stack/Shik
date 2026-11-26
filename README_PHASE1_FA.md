# شیک — فاز ۱

## پیش‌نیازها
- Android Studio نسخه‌ای که از Android Gradle Plugin 8.6.1 پشتیبانی کند
- JDK 17
- Android SDK Platform 34 و Build Tools سازگار
- Gradle Wrapper نسخه 8.7 (از داخل Android Studio قابل همگام‌سازی است)

## وارد کردن فایل‌ها
1. پروژه را از حالت ZIP خارج کنید و پوشه `Shik` را در Android Studio باز کنید.
2. لوگوی ارسالی در مسیر `app/src/main/res/drawable-nodpi/ic_shik_logo.png` قرار گرفته است.
3. فونت ارسالی در مسیر `app/src/main/res/font/vazirmatn_medium.ttf` قرار گرفته است.
4. سپس Gradle Sync را اجرا کنید.

## نکته فونت
فقط فایل Medium از Vazirmatn دریافت شده است. بنابراین در این فاز همان وزن Medium ثبت شده و برای وزن‌های دیگر از تنظیمات وزن Compose استفاده می‌شود؛ برای خروجی دقیق‌تر، فایل‌های واقعی Regular و Bold نیز باید جداگانه اضافه شوند.

## نکته مجوزها
مجوزهای حساس در Manifest صرفاً اعلام شده‌اند؛ اعلام مجوز به معنی گرفتن آن از کاربر نیست. در فاز مدیریت دسترسی‌ها باید هر مجوز فقط هنگام استفاده از قابلیت مربوط، با توضیح روشن و با مسیر سازگار با نسخه Android درخواست شود.
`MANAGE_EXTERNAL_STORAGE` مجوز ویژه است و از دیالوگ runtime عادی استفاده نمی‌کند. انتشار عمومی برنامه‌ای که این مجوز را می‌خواهد تابع سیاست‌های Google Play است. دسترسی به رسانه‌های انتخابی بهتر است با Photo Picker و دسترسی به اسناد با Storage Access Framework بررسی شود.

## تصمیمات فنی این فاز
- `compileSdk = 34`, `targetSdk = 34`, `minSdk = 33` (Android 13 and later only)
- Kotlin 2.0.21 و Compose Compiler Plugin هم‌نسخه
- تم روشن با رنگ‌های سفید، یخی و آبی سلطنتی
- جهت RTL/LTR از طریق `ShikAppRoot` و `ShikLanguage`
- سطح Liquid Glass سبک با گرادیان و border؛ عمداً blur محتوای Compose اعمال نشده تا متن و آیکون‌ها تار نشوند و عملکرد دستگاه‌های ضعیف افت نکند.
- مجوزهای Foreground Service برای معماری انتقال در Manifest آماده‌اند؛ خود Service پس از ساخته‌شدن کلاس اجرایی آن در فاز ۶ ثبت خواهد شد تا Manifest به کلاس ناموجود اشاره نکند.

## ساختار
`app/src/main/java/com/shik/app/`
- `MainActivity.kt`
- `ui/locale/ShikLocale.kt`
- `ui/theme/Color.kt`
- `ui/theme/Type.kt`
- `ui/theme/Theme.kt`
- `ui/theme/GlassModifier.kt`

## وضعیت و قدم بعدی
فاز ۱ شامل اسکلت Gradle، Manifest، دارایی‌های برند، پوسته Compose، تایپوگرافی و زیرساخت RTL/LTR است. این مستند وضعیت اولیه فاز ۱ را ثبت می‌کند؛ برای وضعیت فعلی و تغییرات فاز ۲، فایل `README_PHASE2_FA.md` را ببین.
