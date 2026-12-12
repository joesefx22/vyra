# FocusClass (Android Kotlin + Jetpack Compose + Supabase)

تطبيق أندرويد تعليمي يجمع بين **NFC + QR Code** لوضع التركيز (Digital Detox) مع الأسئلة المباشرة، رفع اليد، كشف الخروج اللحظي، وأدوات التعلم المدمجة.

## خطوات التشغيل السريعة
1. افتح لوحة **Supabase Dashboard -> SQL Editor** وشغّل الملفات الثلاثة بالترتيب:
   - `supabase/01_schema.sql`
   - `supabase/02_rls_policies.sql`
   - `supabase/03_rpc_functions.sql`
2. من **Authentication -> Providers -> Email** في Supabase عطّل خيار **Confirm email** لتسريع الدخول داخل الفصل.
3. انسخ `local.properties.example` إلى `local.properties` وضع `SUPABASE_URL` و `SUPABASE_ANON_KEY` ومسار `sdk.dir`.
4. افتح المجلد في **Android Studio** أو استخدم أوامر PowerShell لبناء وتثبيت التطبيق.
