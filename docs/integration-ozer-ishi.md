# איך "עוזר אישי" משתמש בקריין המהיר

המסמך מתאר מה ישתנה באפליקציה הראשית (`ozer-ishi-android`). לא שיניתי בה כלום: הקובץ `Speaker.java`
נערך כרגע בעבודה אחרת. הכול כאן נכתב מול הגרסה 0dd7c5f שלה.

יש שתי דרכים. אפשר להתחיל ב-ב (בלי קול חדש ובלי קוד מקורי), ולעבור ל-א כשהקול המאומן מוכן.

## א. הקריין כמנוע הדיבור (שינוי של שורה + הרשאת חיפוש)

הקריין רשום כמנוע TTS של המערכת (`HakarianTtsService`). העוזר רק מבקש אותו בשם.

1. מתקינים את APK של הקריין ומעתיקים ל-`/sdcard/Hakarian/voice/`:
   `voice.onnx` + `voice.onnx.json` (הקול המאומן, ראו `training/`), `nakdimon.onnx`, `bank.bin`.
2. ב-`Speaker.java`, בבנאי:
   ```java
   tts = new TextToSpeech(ctx, listener, "il.hakarian.lite");
   ```
   ואם `onReady` מקבל שגיאה כשהמנוע הוא הקריין - ליצור שוב בלי שם מנוע (חוזר ל"אהרון" או לברירת המחדל).
3. ב-`AndroidManifest.xml`, בתוך `<queries>` (אנדרואיד 11 ומעלה בלבד; ב-Qin עם 4.4 זה לא נדרש,
   אבל העוזר מכוון ל-targetSdk 36):
   ```xml
   <intent>
       <action android:name="android.intent.action.TTS_SERVICE" />
   </intent>
   ```
4. השאר נשאר כמו שהוא: `setLanguage(new Locale("he", "IL"))`, `UtteranceProgressListener`, חלוקה למשפטים.

מה מקבלים: לכל משפט, בנק המשפטים, אחר כך המטמון, ורק אז סינתזה במקטעים (המקטע הראשון, עד 60 תווים,
מתחיל להישמע מיד). כל משפט מסונתז נשמר במטמון (עד 40MB), אז תשובה שחוזרת נשמעת מיד מהפעם השנייה.

מגבלות:
- בלי `voice.onnx`, משפט שלא בבנק לא יישמע (המנוע יחזיר שגיאה). לכן א מתאים רק אחרי שיש קול.
- הבנק והמטמון נכונים רק בקצב רגיל (`setSpeechRate` בין 0.9 ל-1.1). בקצב אחר הכול מסונתז ישירות.
- ההכנה הלילית צריכה רשימת משפטים שנשמרת בתהליך של הקריין. העוזר לא יכול לכתוב אותה בדרך הזו;
  לשם כך צריך בהמשך ערוץ קטן (למשל Intent עם רשימת המשפטים). לא מימשתי.

## ב. ספריית הקול בתוך העוזר, רק בנק + "אהרון" (בלי קוד מקורי)

תשובות בתבנית קבועה (שעה, תאריך, זמני היום, פרשה, חגים) נשמעות מיד מהבנק, וכל השאר ממשיך ב"אהרון" כמו היום.
אין כאן ONNX ואין ספריות `.so`, אז זה לא מגדיל את העוזר כמעט.

1. `settings.gradle`:
   ```groovy
   include ':voice'
   project(':voice').projectDir = new File(rootDir, '../hakarian-44-android/voice')
   ```
   ו-`app/build.gradle`: `implementation project(':voice')`. (או להעתיק את התיקייה `voice` למאגר.)
2. עטיפה ל-TTS הקיים כ-`Fallback` (מקריא משפט וחוזר כשסיים):
   ```java
   final class TtsFallback implements il.hakarian.voice.Fallback {
       private final TextToSpeech tts;
       private volatile CountDownLatch done;
       TtsFallback(TextToSpeech tts) { this.tts = tts; }
       /** לקרוא מ-onDone/onError של ה-UtteranceProgressListener כשה-id מתחיל ב-"fb". */
       void finished() { CountDownLatch d = done; if (d != null) d.countDown(); }
       @Override public void speakBlocking(String s) throws InterruptedException {
           done = new CountDownLatch(1);
           // כמו say() הקיים, עם id שמתחיל ב-"fb"
           say(s, "fb");
           done.await();
       }
       @Override public void stop() { tts.stop(); finished(); }
   }
   ```
3. ב-`Speaker`:
   ```java
   PhraseBank bank = PhraseBank.open(new File(Environment.getExternalStorageDirectory(), "Hakarian/voice/bank.bin"));
   Narrator narrator = new Narrator(new VoiceStack(bank, null, null), new PcmPlayer(), new TtsFallback(tts));
   // speak(text):  narrator.speak(text, completed -> main.post(this::done));
   // stop():       narrator.stop();
   // shutdown():   narrator.release(); bank.close();
   ```
   `Narrator` עובד בתהליכונים משלו, מקריא משפט-משפט לפי הסדר: מה שבבנק מהבנק, השאר דרך `TtsFallback`.
   `setTrace` מראה מאיפה הגיע כל משפט - כדאי לכתוב ל-`Files.log` בזמן הבדיקה ב-Qin.
4. את `bank.bin` בונים ב-Actions של הקריין (`phrasebank`) ומעתיקים למכשיר. כשמשנים משפטים קבועים בעוזר,
   מעדכנים את `tools/phrasebank/app_phrases.txt` (הסקריפט `extract_app_phrases.py` קורא את קוד העוזר) ובונים שוב.

שימו לב: הבנק נבנה עם קול saspeech, ו"אהרון" הוא קול אחר. משפט שחציו בבנק וחציו לא יישמע בשני קולות.
`Narrator` לא מערבב בתוך משפט אחד: משפט שלם הולך לבנק רק אם כל המילים שלו בבנק.

## ג. אחרי שיש קול מאומן (בתוך העוזר)

אפשר גם להכניס את הסינתזה עצמה לעוזר (ORT + `hakarian_jni.cpp` + `PiperSynth`), ואז גם המטמון וההכנה הלילית
(`PrecacheScheduler.setFactory`, `setTexts`, `schedule`) עובדים בתוך העוזר. זה מוסיף כ-10MB של ספריות ועוד
קבצי מודל, ומשכפל קוד מקורי בין שתי אפליקציות. ההמלצה שלי: א, כי הקוד המקורי נשאר במקום אחד.

## מה למדוד ב-Qin
- ב: זמן מהבקשה עד הצליל הראשון לשאלת שעה, לפני ואחרי.
- א: הזמן עד הצליל הראשון למשפט חדש (לא בבנק ולא במטמון), וזיכרון התהליך של הקריין עם קול + Nakdimon.
