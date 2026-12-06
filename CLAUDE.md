# הקריין 4.4

אפליקציית ניסיון (Java + JNI, minSdk 19, armeabi-v7a בלבד) להרצת מודל קול Piper/ONNX בעברית על אנדרואיד 4.4. מכשיר יעד: Xiaomi Qin 1S+ (מקשים, 512MB RAM).

## מבנה
- `app/src/main/cpp/hakarian_jni.cpp` - גשר ל-C API של ONNX Runtime (load/synth/free). כניסות Piper: input, input_lengths, scales, sid.
- `app/src/main/java/il/hakarian/lite/` - `MainActivity` (מסך ניסיון, נגיש במקשים), `PiperVoice` (json + IPA למזהים), `Native`.
- `app/src/main/cpp/ort/` - לא במאגר; ה-CI בונה ORT ומעתיק לכאן.

## בנייה
- רק ב-GitHub Actions. לא לבנות מקומית ולא להוריד SDK/NDK.
- ORT v1.16.0 (מה-fork של intel, כי microsoft/onnxruntime לא זמין) נבנה מקוד מקור ל-API 19 עם NDK r25c (25.2.9519653), במטמון לפי מפתח בקובץ ה-workflow. שינוי דגלי ORT -> להעלות את הסיומת `-v1` במפתח.
- `ndkVersion` ב-app/build.gradle חייב להתאים ל-NDK שבנה את ORT. STL: c++_static בשניהם.

## מלכודות
- מתחת ל-API 23 המקשר לא מוצא תלויות לבד: `Native` טוען `onnxruntime` לפני `hakarian`.
- זיכרון: arena ו-mem pattern כבויים בכוונה (512MB).
- מודל הניקוד של Phonikud (~300MB) לא מתאים למכשיר היעד; הניסיון בודק רק את מודל הקול.

## תוצאות מדידה ב-Qin 1S+ (2 ליבות, 4.4.4) - 2026-12-06
- מקורי shaul.onnx (62MB): טעינה ~15s, RTF 2.1-2.5, זיכרון ~87MB. שמע ראשון אחרי ~1.2s.
- int8 מלא (19MB, ConvInteger): טעינה ~32s, RTF 7.1-7.5 (איטי פי 3!), זיכרון ~50MB. במחשב x86 דווקא מהיר ב-22%.
- int8 בלי /dec/ (21MB): RTF 2.3-2.5 - ללא שיפור.
- 4 תהליכונים על 2 ליבות: RTF ~11 - תמיד 2.
- מסקנה: dynamic int8 לא כדאי ב-armv7. להקראה רציפה צריך מודל קטן יותר בארכיטקטורה (Piper low) - דורש אימון. בינתיים העוזר משתמש ב"אהרון" דרך TextToSpeech של המערכת.
- באג ידוע: פתיחה מחדש של ה-Activity משאירה worker ישן רץ ברקע (מעוות מדידות).
