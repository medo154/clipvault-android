# ClipVault (Offline-First Clipboard & Screenshot Vault for Pixel 6 / Android 16)

تطبيق أندرويد خفيف لحفظ النصوص والروابط والأكواد والصور (WebP) محلياً بدون إنترنت، ثم مزامنتها تلقائياً عند الاتصال بشبكة **Wi-Fi** إلى حسابك على **Google Drive** داخل ملفات Markdown شهرية (`ClipVault/YYYY-MM.md`) مع نسخة Google Doc مرافقة (`ClipVault/YYYY-MM_Gemini`) ليقرأها **Gemini** مباشرة عبر إضافة `@Google Drive`.

---

## الميزات الأساسية
- **متوافق مع Android 10–16 (Pixel 6):**
  - التقاط عبر **Share Sheet** (نصوص، روابط، وصور مفردة أو متعددة حتى 10 صور).
  - حفظ النص المحدد مباشرة من أي تطبيق عبر **Save to ClipVault** (`ACTION_PROCESS_TEXT`).
  - زر **Quick Settings Tile** في شريط الإشعارات العلوي + إشعار سريع اختياري + زر **Save Clipboard (`+`)** داخل التطبيق.
- **ضغط الصور:** تحويل تلقائي محلياً إلى **WebP** (جودة `80%`، تصحيح EXIF، تقليص ذكي مع الحفاظ على Screenshots الطويلة).
- **أمان وخصوصية:**
  - احترام علم النظام `EXTRA_IS_SENSITIVE` بشكل غير مشروط.
  - فلتر محلي لأكواد OTP (عربي/إنجليزي)، أرقام الكروت البنكية (Luhn)، ومفاتيح الـ API وروابط قواعد البيانات.
  - استثناء تطبيقات البنوك ومديري كلمات المرور عند توفر مصدر موثوق من النظام، مع بوابة موافقة للعناصر غير منسوبة المصدر.
  - تشفير رابط الـ Apps Script والـ Token بـ **Google Tink (AES-256-GCM)** مع تعطيل النسخ الاحتياطي السحابي (`allowBackup="false"`).
- **Offline-First + Wi-Fi Sync:** قاعدة بيانات Room محلية، ومزامنة مجدولة عبر WorkManager بشرط `NetworkType.UNMETERED` (Wi-Fi فقط).
- **الواجهة:** Material 3 + Dynamic Color + Dark Mode + تبديل عربي / إنجليزي.

---

## خطوات التشغيل وبناء ملف الـ APK (خطوة بخطوة)

### 1. تجهيز جسر Google Apps Script على حسابك
1. افتح [script.google.com](https://script.google.com) وأنشئ مشروعاً جديداً (**New project**).
2. انسخ كامل محتوى الملف [`google-apps-script/Code.gs`](google-apps-script/Code.gs) والصقه داخل المحرر.
3. من **Project Settings** $\leftarrow$ **Script Properties** أضف خاصية جديدة:
   - **Property:** `CLIPVAULT_TOKEN`
   - **Value:** كلمة سر طويلة وعشوائية من اختيارك (احفظها لإدخالها في التطبيق).
4. اضغط **Deploy** $\leftarrow$ **New deployment** $\leftarrow$ نوع **Web app**:
   - **Execute as:** `Me`
   - **Who has access:** `Anyone` (مؤمّن عبر `CLIPVAULT_TOKEN`).
5. وافق على صلاحيات Google Drive، وانسخ رابط الـ **Web app URL** (`https://script.google.com/macros/s/.../exec`).

> ملاحظة: إذا لم تكن بحاجة للنسخة المرافقة Google Doc الخاصة بـ Gemini، غيّر `ENABLE_GEMINI_DOC_MIRROR = false` في أعلى `Code.gs`.

---

### 2. بناء وتحميل ملف الـ APK عبر GitHub Actions
1. ارفع هذا المجلد إلى مستودع GitHub (عام أو خاص):
   ```powershell
   git init
   git add .
   git commit -m "feat: ClipVault v0.1.0"
   git branch -M main
   git remote add origin https://github.com/<USERNAME>/<REPO>.git
   git push -u origin main
   ```
2. افتح تبويب **Actions** في المستودع على GitHub:
   - *(اختياري لتثبيت Gradle Wrapper داخل المستودع)* شغّل workflow باسم **`Bootstrap Gradle Wrapper`** يدوياً مرة واحدة (`Run workflow`).
   - سيتم تشغيل **`Android CI`** تلقائياً عند كل `push` (يقوم بتشغيل كل اختبارات الوحدة والـ Lint وبناء الـ APK).
3. بعد نجاح الـ Workflow، انزل إلى قسم **Artifacts** وحمّل:
   - **`clipvault-installable-debug-apk`** (يحتوي على `app-debug.apk` الجاهز للتثبيت مباشرة على Pixel 6).
   - *(ملاحظة: `clipvault-release-apk` يكون غير موقّع إلا إذا أضفت Keystore secrets في إعدادات GitHub)*.

---

### 3. التثبيت والاستخدام على Pixel 6 (Android 16)
1. انقل `app-debug.apk` إلى موبايلك وثبّته (اسمح بالتثبيت من مصدر المتصفح/الملفات عند الطلب).
2. افتح **Settings** داخل التطبيق (أيقونة الترس):
   - أدخل **Apps Script Web App URL** و**Secret Token** واضغط **Save Sync Config**.
   - أضف زر **Save Clip** إلى شريط الإعدادات السريعة (**Quick Settings**) في Pixel 6.
3. لحفظ أي شيء:
   - شاركه لـ **ClipVault** من قائمة Share، أو حدّد النص واختر **Save to ClipVault**، أو اضغط **Save Clip** في الشريط العلوي.
   - العناصر المجهولة المصدر تظهر بشارة **Needs approval**؛ اضغط **Approve for Sync** لاعتمادها، وستُرفع تلقائياً عند اتصالك بالـ Wi-Fi (أو فوراً عند الضغط على زر المزامنة في الشريط العلوي).

---

### 4. سؤال Gemini عن محفوظاتك من Google Drive
افتح تطبيق **Gemini** على موبايلك وتأكد من تفعيل إضافة **Google Workspace**، ثم اسأله مباشرةً، مثلاً:
- `@Google Drive لخص أهم الروابط والملاحظات المحفوظة في مجلد ClipVault لشهر 2026-12`
- `@Google Drive هات كل الأكواد أو الأوامر التي حفظتها في ClipVault/2026-12_Gemini`
