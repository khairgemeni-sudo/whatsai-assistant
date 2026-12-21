# 💡 WhatsAI Assistant — مساعد واتساب الذكي للصور

تطبيق أندرويد ذكي ومصمم بلغة **Kotlin** و **Jetpack Compose** يعمل تحت إمرتك الكاملة: بمجرد أن تستلم صورة تحتوي على سؤال أو نص على **واتساب (WhatsApp / WhatsApp Business)**، يقوم التطبيق تلقائياً بقراءة النص وتحليل الصورة عبر **الذكاء الاصطناعي المخصص (Custom AI + OCR)** وعرض الإجابة فوراً **وأنت لا تزال داخل محادثة الواتساب** — إما عبر **فقاعة عائمة ذكية (Floating Bubble)** أو **إشعار منسدل فوري (Heads-Up Notification)** مع زر نسخ بضغطة واحدة!

---

## ✨ المميزات الرئيسية (Key Features)

1. **⚡ التقاط مزدوج فوري لصور واتساب (Dual Instant Image Detection)**
   - **عبر الإشعارات (`WhatsAppNotificationListener`)**: يلتقط الصور الواردة في إشعارات واتساب وواتساب للأعمال فور وصولها.
   - **أثناء فتح المحادثة (`AssistantMonitorService` + `MediaStore Observer`)**: حتى لو كنت فاتحاً لمحادثة واتساب بالفعل (حيث يكتم واتساب الإشعارات تلقائياً)، يلتقط المساعد الصورة الجديدة فور نزولها في الجهاز مع استثناء الصور المرسلة منك (`/Sent`) ومنع التكرار ببصمة الصورة (`SHA-256 Visual Hash`).

2. **🧠 قراءة النصوص العربية والإنجليزية والرموز بدقة 100% (OCR + Multimodal Custom AI)**
   - استخراج نصي أولي سريع على الجهاز باستخدام **Google ML Kit Text Recognition**.
   - إرسال الصورة المضغوطة + النص المستخرج + **تعليماتك المخصصة (System Prompt)** مباشرة إلى:
     - **Google Gemini Multimodal Vision** (`gemini-2.5-flash` أو أي نموذج تختاره)، أو
     - أي خادم **OpenAI-Compatible Custom API** (`gpt-4o-mini` أو خادمك الخاص).

3. **💬 ظهور الإجابة فوراً وأنت داخل واتساب (Instant In-WhatsApp Delivery)**
   - **فقاعة عائمة قابلة للسحب (`FloatingBubbleService`)**: تظهر فوق شاشة الواتساب مباشرة، يمكنك سحبها لأي مكان، تصغيرها أو تكبيرها، نسخ الإجابة بضغطة زر ولصقها في المحادثة، أو إغلاقها.
   - **إشعار منسدل علوي (`Heads-Up Notification`)**: ينسدل أعلى الشاشة وأنت في الواتساب مع نص الإجابة الكامل (`BigTextStyle`) وزر **📋 نسخ الإجابة** وزر **⏹ إيقاف المساعد**.
   - يمكنك الاختيار من داخل التطبيق بين: **(إشعار منسدل فقط)** أو **(فقاعة عائمة فقط)** أو **(الاثنين معاً)**.

4. **🎛️ تحكم كامل بالتشغيل والإيقاف متى شئت (4 طرق للتحكم ON / OFF)**
   - **مفتاح التشغيل الرئيسي الكبير** داخل واجهة التطبيق.
   - **مربع الإعدادات السريعة في شريط هاتفك العلوي (`QuickToggleTileService`)**: شغّل المساعد أو أوقفه بضغطة واحدة من شريط إشعارات الأندرويد دون الخروج من واتساب.
   - **زر "⏹ إيقاف المساعد"** المدمج مباشرة في إشعار المراقبة الهادئ وفي إشعارات الإجابات.

---

## 🏗️ المعمارية وهيكل المشروع (Project Architecture)

```text
app/src/main/java/com/whatsai/assistant/
├── MainActivity.kt                     # واجهة التحكم العربية (Jetpack Compose RTL Dashboard)
├── WhatsAIApp.kt                       # تهيئة قنوات الإشعارات عالية الأولوية
├── ai/
│   └── CustomAiClient.kt               # الاتصال بـ Gemini Vision أو أي Custom OpenAI Endpoint
├── ocr/
│   └── OcrExtractor.kt                 # قراءة النص المحلي السريع عبر Google ML Kit
├── pipeline/
│   └── ImageQuestionPipeline.kt        # المنسق الذكي: منع التكرار -> OCR -> AI -> إظهار الإجابة
├── service/
│   ├── WhatsAppNotificationListener.kt # التقاط الصور مباشرة من إشعارات واتساب
│   ├── AssistantMonitorService.kt      # مراقبة صور واتساب أثناء فتح المحادثة + التحكم بالتشغيل
│   └── QuickToggleTileService.kt       # زر تشغيل/إيقاف سريع في شريط إعدادات النظام العلوي
├── overlay/
│   └── FloatingBubbleService.kt        # الفقاعة العائمة القابلة للسحب والنسخ فوق واتساب
├── notification/
│   ├── AnswerNotificationHelper.kt     # بناء الإشعارات المنسدلة الفورية (Heads-Up)
│   └── NotificationActionReceiver.kt   # نسخ الإجابة للحافظة بضغطة زر من الإشعار
└── data/
    ├── AssistantPreferences.kt         # حفظ حالة التشغيل ومفتاح الـ API ونوع العرض (DataStore)
    └── AnswerHistoryRepository.kt      # سجل فوري لآخر الإجابات داخل التطبيق
```

---

## 🚀 طريقة التشغيل والتثبيت (Getting Started)

### الطريقة الأولى: تحميل ملف الـ APK الجاهز من GitHub Actions
1. افتح تبويب **Actions** في هذا المستودع على GitHub.
2. اضغط على أحدث عملية بناء ناجحة (**Android CI - Build Debug APK**).
3. حمّل ملف **`whatsai-assistant-debug-apk`** وثبّته على هاتفك الأندرويد (Android 8.0+ / API 26+).

### الطريقة الثانية: الفتح عبر Android Studio
1. استنسخ المستودع:
   ```bash
   git clone https://github.com/khairgemeni-sudo/whatsai-assistant.git
   ```
2. افتح المجلد في **Android Studio Ladybug** (أو أحدث) مع **JDK 17**.
3. اضغط **Run ▶️** لتثبيت التطبيق على هاتفك مباشرة.

---

## ⚙️ إعداد التطبيق لأول مرة على هاتفك

1. افتح تطبيق **WhatsAI Assistant**.
2. فعّل الصلاحيات الثلاث من البطاقة المخصصة بضغطة زر:
   - **قراءة إشعارات صور واتساب** (Notification Access).
   - **الفقاعة العائمة فوق التطبيقات** (Appear on Top / Draw Overlays).
   - **إظهار الإشعارات وقراءة صور واتساب الواردة**.
3. أدخل **مفتاح الذكاء الاصطناعي (`API Key`)** (مثل مفتاح Google Gemini المجاني من Google AI Studio أو مفتاح OpenAI/Custom API) وعدّل **الـ System Prompt** كما تحب، ثم اضغط **حفظ الإعدادات**.
4. اضغط زر **"اختبار فوري"** لتجربة ظهور الفقاعة العائمة والإشعار المنسدل أمامك مباشرة!
5. شغّل المفتاح الرئيسي **(ON)** متى أردت بدء العمل، وأوقفه **(OFF)** متى شئت.
