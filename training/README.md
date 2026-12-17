# אימון קול עברי מהיר (Piper x_low) - מתכון ל-Colab

המטרה: קול שרץ על ה-Qin מהר יותר מ-he_IL-saspeech-medium (נמדד: פי 2.1–2.5 מזמן אמת),
ומאומן על **אותה המרה להגייה שרצה במכשיר** (`HebrewG2P.java`), כדי שמה שהקול למד הוא בדיוק מה שהוא יקבל.

את האימון עצמו לא הרצתי (אין כאן GPU). כל הדגלים והנתיבים כאן נבדקו מול piper1-gpl גרסה 1.9.1
(`docs/TRAINING.md` והקוד), אבל המתכון כולו לא רץ מקצה לקצה.

**Kaggle:** `kaggle_train.ipynb` עושה את אותו הדבר ב-Kaggle (כרטיס גרפי בחינם, הרצות של עד 12 שעות).
מייבאים אותה ב-File > Import Notebook, מפעילים GPU ו-Internet ב-Settings, ומריצים ב-Save & Run All (Commit).
כל הרצה עוצרת לבד אחרי כ-10:45 שעות, מייצאת `voice.onnx` ושומרת `last.ckpt` ב-Output. כדי להמשיך מצרפים את
ה-Output של הגרסה הקודמת ב-Add Input, והמחברת ממשיכה ממנו לבד.

המחברת `colab_train.ipynb` מריצה את שלבים 1–3 ב-Colab. היא מושכת את הקוד מ-GitHub,
כרגע מהענף `narrator-fast` (משנים את `BRANCH` ל-`main` אחרי מיזוג). פותחים אותה ב-Colab: File > Open notebook > GitHub, המאגר `YairDaniel11/hakarian-44-android`, הענף `narrator-fast`.

## שלב 0: למדוד לפני שמאמנים (חשוב)

ב-x_low משתנים רק ערוצי המקודד (96/96/384 במקום 192/192/768). המפענח (vocoder), שלוקח את רוב הזמן,
נשאר כמו ב-medium. לכן ייתכן שהשיפור יהיה צנוע. לפני שמשקיעים ימי אימון, בודקים את המהירות עם מודל לא מאומן
באותו גודל (המהירות תלויה בגודל, לא במשקלים):

```
pip install "piper-tts[train]==1.9.1"
python3 export_untrained.py medium.onnx
python3 export_untrained.py x_low.onnx --hidden 96 --inter 96 --filter 384
python3 export_untrained.py x_low_dec128.onnx --hidden 96 --inter 96 --filter 384 --upsample-initial 128
```

מעתיקים כל זוג (`.onnx` ו-`.onnx.json`) לתיקייה `/sdcard/Hakarian` ומודדים באפליקציה (בוחרים בכפתור "מודל" ולוחצים "הקרא"). אפשר גם להוריד אותם מוכנים: Actions > speedtest > speed-test.
הוא ישמיע רעש - זה צפוי. משווים את היחס "זמן סינתזה / אורך השמע" בלוג, לא את הזמן עצמו.
- אם x_low כמעט לא מהיר יותר מ-medium, כדאי לבדוק את `x_low_dec128` (מפענח צר יותר). הוא לא יכול להתחיל
  מהמפענח של נקודת medium, אז הוא צריך יותר אימון.
- אם גם זה לא מספיק, נשארים עם בנק המשפטים + מטמון + הכנה לילית: הם נותנים תשובה מיידית בלי קשר למהירות הקול.

**נמדד על ה-Qin ב-17.12 (2 תהליכונים, אותו משפט):** medium RTF 2.15, x_low RTF 1.82, x_low_dec128 RTF 0.77
(שמע ראשון אחרי 0.3 שניות במקום 0.9). רק x_low_dec128 מהיר מזמן אמת, ולכן המתכון מאמן אותו
(`--model.upsample_initial_channel 128`). המפענח שלו לא מתחיל מנקודת medium, אז צריך יותר אימון.

## שלב 1: נתונים

- **SASPEECH** (OpenSLR 134): כ-30 שעות, מתוכן כ-4 שעות בתמלול ידני. רישיון: שימוש לא מסחרי בלבד (ועוד הגבלות -
  לקרוא את התנאים ב-https://www.openslr.org/134/). האפליקציה חינמית, אז זה מתאים, אבל אין להפיץ את הקול לשימוש מסחרי.
- הגרסה הנוחה: `Phonikud/saspeech` ב-Hugging Face, עם טקסט מנוקד. התיקייה `saspeech_manual` (כ-3 שעות, כ-7GB)
  היא בתמלול ידני. כדאי להתחיל רק ממנה.
- `prepare_saspeech.py` מוריד שורות עם ספרות או אותיות לועזיות, מנקה סימנים שאינם ניקוד רגיל, ומריץ את
  `HebrewG2P` של האפליקציה. התוצאה: `metadata.csv` בפורמט `קובץ.wav|פונמות`.
- השמע ב-44.1kHz; Piper מוריד ל-22050 בעצמו בזמן ההכנה.

## שלב 2: אימון

נקודת ההתחלה: `he/he_IL/saspeech/medium/epoch=1999-step=484000.ckpt` מתוך
https://huggingface.co/datasets/rhasspy/piper-checkpoints (כ-849MB).

```
python3 -m piper_tts.train fit \
  --data.voice_name he_IL-hakarian-x_low \
  --data.phoneme_type text \
  --data.csv_path /content/data/metadata.csv \
  --data.audio_dir /content/saspeech/saspeech_manual/wav \
  --data.cache_dir /content/drive/MyDrive/hakarian/cache \
  --data.config_path /content/drive/MyDrive/hakarian/he_IL-hakarian-x_low.onnx.json \
  --data.batch_size 16 \
  --model.sample_rate 22050 \
  --model.hidden_channels 96 --model.inter_channels 96 --model.filter_channels 384 \
  --model.upsample_initial_channel 128 \
  --model.warmstart_ckpt /content/ckpt/epoch=1999-step=484000.ckpt \
  --trainer.max_epochs 2000 \
  --trainer.default_root_dir /content/drive/MyDrive/hakarian/runs
```

- `--data.phoneme_type text`: העמודה השנייה היא כבר פונמות. הן עוברות למזהים לפי המפה הרגילה של Piper,
  אותה מפה שעליה אומנה נקודת ההתחלה, כך שהטבעות הפונמות מתאימות.
- `--model.warmstart_ckpt`: מעתיק כל משקל שהצורה שלו זהה. ב-x_low המקודד בגודל אחר, אז הוא מתחיל מאפס
  ורוב המפענח מועתק. ב-`x_low_dec128` גם המפענח לא יועתק.
- 2,000 סבבים: ההמלצה של Piper לכיול על פחות מ-5 שעות שמע. קצב הלמידה יורד לאורך כל הריצה, אז קובעים את המספר מראש.
- זמן: לפי התיעוד, ב-3090 בערך 25 שניות לסבב לכל שעת שמע, כלומר עשרות שעות לכל הריצה. ב-T4 החינמי של Colab
  זה איטי יותר, ולכן זה יתפרס על הרבה ישיבות. ממשיכים מנקודה שמורה ב-Drive עם `--ckpt_path .../last.ckpt`
  (ואז `--trainer.max_epochs` כולל את מה שכבר נעשה). אפשרות חינמית נוספת: שעות ה-GPU השבועיות של Kaggle.
- `--data.batch_size 16`: אם יש שגיאת זיכרון ב-GPU, יורדים ל-8.

## שלב 3: ייצוא ובדיקה

```
python3 -m piper_tts.train.export_onnx \
  --checkpoint /content/drive/MyDrive/hakarian/runs/lightning_logs/version_0/checkpoints/last.ckpt \
  --output-file /content/drive/MyDrive/hakarian/he_IL-hakarian-x_low.onnx
```

- הקובץ `he_IL-hakarian-x_low.onnx.json` נכתב כבר בזמן האימון (`--data.config_path`); הוא צריך לשבת ליד ה-onnx.
- לפני שמעבירים למכשיר: להאזין ל-`last.ckpt` מול נקודות `val_mos` הטובות, על משפטים שלא היו באימון.
- במכשיר: מעתיקים ל-`/sdcard/Hakarian/voice/voice.onnx` ו-`voice.onnx.json`.
- בונים מחדש את בנק המשפטים עם הקול החדש (`tools/phrasebank`, עם `--g2p-classes`), כדי שהבנק והסינתזה יישמעו אותו דבר.

## מה צריך למדוד ב-Qin

1. יחס הזמן (RTF) של x_low מול medium (שלב 0), ואחרי האימון שוב עם הקול האמיתי.
2. זמן הניקוד של Nakdimon למשפט קצר (המודל כ-21MB; לא נמדד במכשיר).
3. זיכרון: קול + Nakdimon יחד ב-512MB.
4. הזמן עד הצליל הראשון לתשובה שלא בבנק ולא במטמון (המקטע הראשון עד 60 תווים).

## רישוי

- SASPEECH: לא מסחרי בלבד, עם הגבלות נוספות בתנאים.
- piper1-gpl (קוד האימון): GPL-3.0. משמש רק ככלי; הקוד כאן לא מעתיק ממנו.
- Nakdimon: MIT (Elazar Gershuni). `nakdimon.onnx` מגיע בחבילת `piper-tts` (`piper_tts/hebrew/nakdimon.onnx`).
- `HebrewG2P.java` נכתב מאפס (לא הועבר מ-`hebrew_ipa.py` של piper1-gpl, שהוא GPL).
