# בנק המשפטים

קטעי שמע מוכנים מראש לכל מה שהעוזר אומר בתבנית קבועה: שעות, מספרים, תאריכים לועזיים ועבריים,
ימים, חודשים, שמות הפרשות, החגים וזמני היום, ומשפטים קבועים מהאפליקציה.
בזמן ריצה הקריין מחבר את הקטעים (חפיפה של 12 מ"ש) ומשמיע מיד, בלי סינתזה.

## איך בונים

הכי פשוט: ב-GitHub, **Actions > phrasebank > Run workflow**. בסוף הריצה יש להוריד את ה-artifact `bank`
(בתוכו `bank.bin`) ואת `bank-wav` (כל קטע כקובץ wav, עם `index.tsv`) כדי להאזין.

במחשב (Python 3.9 ומעלה, Java 8 ומעלה):

```
pip install "piper-tts==1.9.1" numpy
python3 -m piper_tts.download_voices he_IL-saspeech-medium --download-dir voices
mkdir -p build/bp
javac -encoding UTF-8 -d build/bp voice/src/main/java/il/hakarian/voice/{BankPhrases,HebrewSpeech,HebrewNumbers}.java
java -cp build/bp il.hakarian.voice.BankPhrases tools/phrasebank/app_phrases.txt > build/phrases.tsv
python3 tools/phrasebank/build_bank.py build/phrases.tsv build/bank.bin --model voices/he_IL-saspeech-medium.onnx --wav-dir build/wav
```

## הקבצים

- `app_phrases.txt` - שמות ומשפטים קבועים מהאפליקציה הראשית. מעדכנים כשהיא משתנה:
  `python3 tools/phrasebank/extract_app_phrases.py ../ozer-ishi-android > tools/phrasebank/app_phrases.txt`
  (הסקריפט רק קורא את קובצי ה-Java, לא מריץ אותם).
- `word_niqqud.tsv` - ניקוד מתוקן למילים שנשמעות לא נכון. אחרי האזנה מוסיפים כאן ובונים שוב.
- `build_bank.py` - הסינתזה, חיתוך שקט, עוצמה אחידה לכל הבנק, ודחיסת IMA ADPCM.
  `--fake` בונה בנק של צלילים בלי Piper, לבדיקת הפורמט.
- `ima_adpcm.py` - זהה בדיוק ל-`Adpcm.java` (בדיקת `PythonParityTest` מוודאת).

## למכשיר

מעתיקים את `bank.bin` ל-`/sdcard/Hakarian/voice/bank.bin` (שם `VoiceHolder` של האפליקציה מחפש אותו). ה-artifact `device-files` כולל גם את `nakdimon.onnx` לאותה תיקייה.
גודל משוער: כ-950 קטעים, כמה מגה-בייט.

## רישוי

הקול he_IL-saspeech-medium אומן על SASPEECH, שמותר לשימוש לא מסחרי בלבד. האפליקציה מופצת בחינם - מתאים.
Piper (piper-tts) ברישיון GPL-3; משתמשים בו רק בבנייה, הוא לא נכנס לאפליקציה.
