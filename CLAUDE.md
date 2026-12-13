# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

# הקריין 4.4

אפליקציית מעבדה (Java + JNI, minSdk 19) לעברית קולית אופליין על אנדרואיד 4.4: הקראה במודל Piper/ONNX והכתבה ב-zipformer2, שתיהן מעל ONNX Runtime שנבנה מקוד מקור. מכשיר יעד: Xiaomi Qin 1S+ (מקשים, 2 ליבות, 512MB RAM). כל התקשורת עם המשתמש - בעברית בלבד.

מה שהוכח כאן עובר לאפליקציה "עוזר אישי" (תיקייה שכנה `../עוזר אישי`): קוד ההכתבה (`asr_jni.cpp`) מועתק לשם כמעט כמו שהוא - תיקון באחד מחייב בדיקה גם בשני.

## בנייה והרצה
- רק ב-GitHub Actions (`.github/workflows/build.yml`). לא לבנות מקומית ולא להוריד SDK/NDK. בדיקות יחידה (JUnit, בלי מכשיר) יש רק לספריית `voice`: `gradle :voice:testDebugUnitTest` (רצות ב-CI לפני ה-APK).
- כל push ל-main מפעיל בנייה ומפרסם Release בשם `build-<run_number>` (ה-CI מחליף את `versionCode` במספר הריצה). לעקוב אחרי הריצה לבד: `gh run list -L 1`, `gh run view <id> --log-failed`. הרשת (NetFree) מנתקת לפעמים - לנסות שוב.
- ה-workflow: job `ort` (מטריצה armeabi-v7a/API 19 למכשיר, arm64-v8a/API 21, x86_64/API 21 לבדיקה ב"גשר" במחשב; ל-64 ביט `max-page-size=16384` ובדיקת יישור 16KB ב-APK) -> job `app` שמוריד את ORT ל-`app/src/main/cpp/ort/` ובונה עם `gradle assembleDebug --continue` (Gradle 8.7, AGP 8.5.2, בלי wrapper ובלי AndroidX).
- ORT v1.16.0 מה-fork של intel (microsoft/onnxruntime לא זמין), בלי submodules; Eigen משוכפל מ-GitLab ומועבר ב-`FETCHCONTENT_SOURCE_DIR_EIGEN` (הארכיון נכשל בבדיקת SHA1). נבנה ~20 דקות ונשמר במטמון. שינוי דגלי ORT -> להעלות את הסיומת `-v1` במפתח המטמון.
- `ndkVersion` ב-app/build.gradle חייב להתאים ל-NDK שבנה את ORT (r25c, 25.2.9519653 - האחרון שתומך ב-API 19). STL: c++_static בשניהם.
- לפני push של קוד C++: לבדוק כל קריאה מול `onnxruntime_c_api.h` של v1.16.0 (כשל קודם: `SetGraphOptimizationLevel` במקום `SetSessionGraphOptimizationLevel`).
- בדיקה במחשב: "גשר" (`gesher-app.cmd install|launch|list`) תומך רק ב-x86_64/arm64; האחסון שלו ב-`%LOCALAPPDATA%\Gesher\data\media\0`.

## ארכיטקטורה
- `hakarian_jni.cpp` - גשר ל-C API של ORT: `load(path, threads)` מחזיר מצביע כ-`jlong`, `synth(handle, ids, noise, length, noiseW, sid)` מחזיר `float[]`, `lastError`, `free`. הטנזורים נבנים לפי שם הכניסה: `input`, `input_lengths`, `scales`, `sid` (אופציונלי).
- `PiperVoice` - קורא את קובץ ה-json (מסיר BOM): `sample_rate`, `inference`, `num_speakers`, `phoneme_id_map`. `toIds` מקודד IPA כמו Piper: `^ _ (id _)* $`.
- `MainActivity` - מסך ניסיון שנבנה בקוד (בלי XML), RTL, נגיש במקשים. ההקראה: worker שמסנתז משפט-משפט -> תור -> `AudioTrack`. מונה `gen` מונע חפיפה בין הקראות.
- תיקיית עבודה `workDir()`: `/sdcard/Hakarian` אם אפשר לכתוב אליה, אחרת `getExternalFilesDir`. שם: מודלים (`x.onnx` + config; `findConfig` מחפש גם `model.config.json` של Phonikud), `test.txt`, `log.txt`, `last.wav`. אם קיים קובץ `autotest` - האפליקציה מקריאה מיד בפתיחה.
- הכתבה (`asr_jni.cpp` + `AsrTokens`): zipformer2 transducer זורם (ivrit-ai/zipformer2-66m-streaming-he, יצוא sherpa-onnx int8) מעל אותו ORT, בלי sherpa. fbank בסגנון kaldi על דגימות בטווח [-1,1], חלונות T=141 בהתקדמות 128 עם מצבי encoder (כניסה i ↔ יציאה i, אתחול באפסים לפי הצורה), פענוח חמדני. מימוש הייחוס ב-Python נבדק מול sherpa-onnx ו-kaldi-native-fbank. קבצים ב-`Hakarian/asr/`: `encoder/decoder/joiner.int8.onnx`, `tokens.txt` (נטפרי חוסם אותו - משחזרים מ-`bpe.model` עם sentencepiece), `test.wav` (16kHz מונו), `autotest` לתמלול אוטומטי בפתיחה. ההקלטה האחרונה נשמרת ל-`asr/last_rec.wav`.
- לוגים: המשתמש מייצא את `log.txt` מכפתור השיתוף ושולח - עדיף על צילומי מסך.
- `להעתקה לטלפון/` (לא במאגר) - מודלים מוכנים להעתקה למכשיר.
- תיעוד: `README.md` (סטטוס, תוצאות, שימוש) ו-`docs/journey.md` (יומן ניסויים כרונולוגי). לעדכן אותם כשמתווספות מדידות.

## קריין מהיר (ענף narrator-fast)
- מודול `voice` (ספריית Android, minSdk 19, Java בלבד): `PhraseBank` (bank.bin, IMA ADPCM), `SpeechCache`, `Narrator` (בנק -> מטמון -> סינתזה במקטעים -> Fallback), `PrecacheScheduler` (JobScheduler ב-21+, AlarmManager ב-19), `HebrewSpeech`/`HebrewNumbers` (טקסט למילים ולמפתחות הבנק), `HebrewG2P` (ניקוד -> פונמות, נכתב מאפס - לא להעתיק מ-hebrew_ipa.py של piper1-gpl, GPL), `NakdimonText` (טבלאות Nakdimon, MIT).
- באפליקציה: `PiperSynth`, `NakdimonOrt` (JNI `nakdimon()`), `VoiceHolder` (מופע יחיד, קבצים ב-`Hakarian/voice/`), `HakarianTtsService` + `CheckVoiceData` + `GetSampleText` (מנוע TTS של המערכת), `HakarianApp` רושם את ההכנה הלילית.
- שינוי ב-`HebrewG2P` משנה את ההגייה: להעלות את `PiperSynth.G2P_VERSION` (מפתח המטמון) ולבנות מחדש בנק לקול text.
- `BankPhrases`/`HebrewSpeech` קובעים את מפתחות הבנק: שינוי בהם מחייב בניית bank.bin מחדש (workflow `phrasebank`).
- אימון: `training/` (Colab, piper1-gpl 1.9.1, `--data.phoneme_type text`). שילוב בעוזר: `docs/integration-ozer-ishi.md`.

## מלכודות
- מתחת ל-API 23 המקשר לא מוצא תלויות לבד: `Native` טוען `onnxruntime` לפני `hakarian`.
- זיכרון: arena ו-mem pattern כבויים בכוונה (512MB).
- מודל הניקוד של Phonikud (~300MB) לא מתאים למכשיר היעד; הניסיון בודק רק את מודל הקול (הקלט הוא IPA).
- קולות Phonikud - לשימוש לא מסחרי בלבד.

## תוצאות מדידה ב-Qin 1S+ (2 ליבות, 4.4.4) - 2026-12-06
- מקורי shaul.onnx (62MB): טעינה ~15s, RTF 2.1-2.5, זיכרון ~87MB. שמע ראשון אחרי ~1.2s.
- int8 מלא (19MB, ConvInteger): טעינה ~32s, RTF 7.1-7.5 (איטי פי 3!), זיכרון ~50MB. במחשב x86 דווקא מהיר ב-22%.
- int8 בלי /dec/ (21MB): RTF 2.3-2.5 - ללא שיפור.
- 4 תהליכונים על 2 ליבות: RTF ~11 - תמיד 2.
- מסקנה: dynamic int8 לא כדאי ב-armv7. להקראה רציפה צריך מודל קטן יותר בארכיטקטורה (Piper low) - דורש אימון. בינתיים העוזר משתמש ב"אהרון" דרך TextToSpeech של המערכת.
- באג ידוע: פתיחה מחדש של ה-Activity משאירה worker ישן רץ ברקע (מעוות מדידות).

## הכתבה ב-Qin 1S+ (build-11, build-12) - 2026-12-07
- zipformer2 int8 (72MB): טעינה ~35s, זיכרון האפליקציה 105MB אחרי טעינה, 133MB אחרי הקלטה של 135s.
- RTF 0.88 - עומד בקצב (encoder ~0.97s לחלון של 1.28s; MatMulInteger ב-armv7 בסדר, בניגוד ל-ConvInteger של Piper). החלון הארוך 1.6s.
- מסיום הדיבור עד טקסט סופי: ~1.7s. תמלול דיבור אמיתי מדויק.
- מאפיינים (fbank) לקחו ~11% מהזמן (14.7s מתוך 135s). תוקן ב-build-12: כל פילטר mel עובר רק על הטווח הלא-אפסי שלו (`binLo`/`binHi`), 20480 -> 477 מכפלות לפריים, תוצאה זהה (נבדק במראה Python). נמדד ב-Qin (test.wav, 4.7s): RTF 0.68, מאפיינים 300ms (~48ms לשנייה במקום ~108), encoder עדיין ~0.96s לחלון - הוא צוואר הבקבוק היחיד.
- "תמלל קובץ" בזמן הקלטה - מ-build-12 כותב הודעה בלוג במקום לא לעשות כלום.
