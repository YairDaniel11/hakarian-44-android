package il.hakarian.lite;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * מסך ניסיון: טעינת מודל קול (Piper/ONNX), הקראת טקסט IPA, ומדידת מהירות וזיכרון.
 * כל הכפתורים נגישים במקשים (מכשירי מקשים כמו Qin).
 */
public class MainActivity extends Activity {

    private static final String SAMPLE =
            "ʃalˈom. ze nisajˈon ʃel hakaʁjˈan beʔandʁˈoid ʔaʁbˈa nekudˈa ʔaʁbˈa.";
    private static final int[] THREADS = {1, 2, 4};
    private static final float[] SPEEDS = {1.0f, 0.85f, 1.2f};
    private static final short[] END = new short[0];

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<File> models = new ArrayList<>();
    private int modelIdx, threadsIdx = 1, speedIdx;

    private Button modelBtn, threadsBtn, speedBtn;
    private EditText input;
    private TextView logView;
    private ScrollView scroll;

    private PiperVoice voice;
    private long handle;
    private volatile boolean stopFlag;
    private volatile int gen; // כל הקראה מקבלת מספר; הקראה ישנה נעצרת כשמתחילה חדשה
    private volatile AudioTrack track;
    private short[] lastPcm;

    // הכתבה: תהליכון נפרד מההקראה, כדי שאפשר יהיה למדוד כל אחד לבד
    private final ExecutorService asrWorker = Executors.newSingleThreadExecutor();
    private Button dictateBtn;
    private TextView asrText;
    private long asrHandle;          // נגיש רק מ-asrWorker
    private AsrTokens asrTokens;     // נגיש רק מ-asrWorker
    private volatile boolean recording;
    private volatile long recordStopMs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        if (Build.VERSION.SDK_INT >= 23 &&
                (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED ||
                 checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.RECORD_AUDIO}, 1);
        }
        scanModels();
        log("תיקיית מודלים: " + modelDir().getAbsolutePath());
        log(deviceInfo());
        // מצב בדיקה אוטומטית: אם קיים הקובץ Hakarian/autotest - טוען ומקריא מיד
        if (new File(workDir(), "autotest").exists()) {
            log("מצב בדיקה אוטומטית");
            speak(input.getText().toString());
        }
        // בדיקה אוטומטית של ההכתבה: אם קיים Hakarian/asr/autotest - מתמלל את asr/test.wav
        if (new File(asrDir(), "autotest").exists()) {
            log("מצב בדיקה אוטומטית - הכתבה");
            transcribeFile();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        scanModels();
    }

    @Override
    protected void onDestroy() {
        stopFlag = true;
        worker.execute(new Runnable() {
            @Override public void run() { freeModel(); }
        });
        worker.shutdown();
        recording = false;
        asrWorker.execute(new Runnable() {
            @Override public void run() {
                if (asrHandle != 0) { Native.asrFree(asrHandle); asrHandle = 0; }
            }
        });
        asrWorker.shutdown();
        super.onDestroy();
    }

    // ---------- UI ----------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(8);
        root.setPadding(p, p, p, p);
        // RTL גם כששפת המכשיר אינה עברית (API 17+)
        if (Build.VERSION.SDK_INT >= 17) root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView title = new TextView(this);
        title.setText("הקריין 4.4 - ניסיון מנוע");
        title.setTextSize(18);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        modelBtn = button(root, "", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!models.isEmpty()) modelIdx = (modelIdx + 1) % models.size();
                updateLabels();
            }
        });
        threadsBtn = button(root, "", new View.OnClickListener() {
            @Override public void onClick(View v) { threadsIdx = (threadsIdx + 1) % THREADS.length; updateLabels(); }
        });
        speedBtn = button(root, "", new View.OnClickListener() {
            @Override public void onClick(View v) { speedIdx = (speedIdx + 1) % SPEEDS.length; updateLabels(); }
        });
        button(root, "טען מודל", new View.OnClickListener() {
            @Override public void onClick(View v) { loadModel(); }
        });

        input = new EditText(this);
        input.setText(SAMPLE);
        input.setMinLines(3);
        input.setGravity(Gravity.TOP | Gravity.LEFT);
        // טקסט IPA הוא משמאל לימין
        if (Build.VERSION.SDK_INT >= 17) {
            input.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            input.setTextDirection(View.TEXT_DIRECTION_LTR);
        }
        root.addView(input, new LinearLayout.LayoutParams(-1, -2));

        button(root, "טען טקסט מ-test.txt", new View.OnClickListener() {
            @Override public void onClick(View v) { loadTestText(); }
        });
        button(root, "הקרא", new View.OnClickListener() {
            @Override public void onClick(View v) { speak(input.getText().toString()); }
        });
        button(root, "עצור", new View.OnClickListener() {
            @Override public void onClick(View v) { stopPlayback(); }
        });
        button(root, "שמור WAV אחרון", new View.OnClickListener() {
            @Override public void onClick(View v) { saveWav(); }
        });
        // ---------- הכתבה (זיהוי דיבור) ----------
        TextView asrTitle = new TextView(this);
        asrTitle.setText("הכתבה (מודל בתיקייה Hakarian/asr)");
        asrTitle.setPadding(0, p, 0, 0);
        root.addView(asrTitle);
        dictateBtn = button(root, "הכתבה: התחל", new View.OnClickListener() {
            @Override public void onClick(View v) { toggleDictation(); }
        });
        button(root, "תמלל קובץ asr/test.wav", new View.OnClickListener() {
            @Override public void onClick(View v) { transcribeFile(); }
        });
        asrText = new TextView(this);
        asrText.setTextSize(20);
        asrText.setGravity(Gravity.RIGHT);
        asrText.setMinLines(2);
        root.addView(asrText, new LinearLayout.LayoutParams(-1, -2));

        button(root, "ייצוא לוגים (שיתוף)", new View.OnClickListener() {
            @Override public void onClick(View v) { exportLogs(); }
        });
        button(root, "רענן רשימת מודלים", new View.OnClickListener() {
            @Override public void onClick(View v) { scanModels(); }
        });

        logView = new TextView(this);
        logView.setTextSize(13);
        logView.setGravity(Gravity.RIGHT);
        logView.setPadding(0, p, 0, 0);
        root.addView(logView);

        scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        updateLabels();
    }

    private Button button(LinearLayout parent, String text, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setOnClickListener(l);
        btn.setFocusable(true);
        parent.addView(btn, new LinearLayout.LayoutParams(-1, -2));
        return btn;
    }

    private void updateLabels() {
        String m = models.isEmpty() ? "לא נמצאו קבצי onnx" : models.get(modelIdx).getName()
                + " (" + (models.get(modelIdx).length() / (1024 * 1024)) + "MB)";
        modelBtn.setText("מודל: " + m);
        threadsBtn.setText("תהליכונים: " + THREADS[threadsIdx]);
        speedBtn.setText("קצב (length_scale): " + SPEEDS[speedIdx]);
    }

    /** שומר כל שורת לוג גם ל-Hakarian/log.txt (כדי שאפשר יהיה לשלוח אותו). */
    private synchronized void appendLogFile(String s) {
        try {
            File dir = workDir();
            if (!dir.isDirectory()) return;
            FileOutputStream out = new FileOutputStream(new File(dir, "log.txt"), true);
            try {
                String line = new java.text.SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new java.util.Date())
                        + " " + s + "\n";
                out.write(line.getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private void log(final String s) {
        appendLogFile(s);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                logView.append(s + "\n");
                scroll.post(new Runnable() {
                    @Override public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
                });
            }
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ---------- models ----------

    /** שולח את הלוג דרך תפריט השיתוף (טקסט, ובאנדרואיד ישן גם הקובץ log.txt). */
    private void exportLogs() {
        String text = "הקריין 4.4 - לוג\n" + deviceInfo() + "\n\n" + logView.getText();
        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(android.content.Intent.EXTRA_SUBJECT, "לוג הקריין 4.4");
        send.putExtra(android.content.Intent.EXTRA_TEXT, text);
        File f = new File(workDir(), "log.txt");
        // file:// מותר רק עד אנדרואיד 6 (באנדרואיד 7+ נשלח טקסט בלבד)
        if (Build.VERSION.SDK_INT < 24 && f.isFile()) {
            send.putExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri.fromFile(f));
        }
        try {
            startActivity(android.content.Intent.createChooser(send, "שליחת לוג"));
        } catch (Throwable t) {
            log("אין אפליקציה לשיתוף: " + t.getMessage());
        }
    }

    /** תיקיית עבודה: Hakarian בזיכרון, ואם אין אליה גישה (אנדרואיד חדש) - התיקייה הפרטית של האפליקציה. */
    private File workDir() {
        File d = modelDir();
        if (d.isDirectory() && d.canWrite()) return d;
        File ext = getExternalFilesDir(null);
        return ext != null ? ext : d;
    }

    private File modelDir() {
        return new File(Environment.getExternalStorageDirectory(), "Hakarian");
    }

    private void scanModels() {
        models.clear();
        File[] dirs = {modelDir(), getExternalFilesDir(null)};
        for (File d : dirs) {
            if (d == null) continue;
            File[] files = d.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".onnx")) models.add(f);
            }
        }
        if (modelIdx >= models.size()) modelIdx = 0;
        updateLabels();
        log("נמצאו " + models.size() + " קבצי onnx");
    }

    /** מחפש את קובץ ההגדרות של המודל: x.onnx.json, x.json, x.config.json, config.json, model.config.json, או json יחיד בתיקייה */
    private static File findConfig(File model) {
        String base = model.getName().substring(0, model.getName().length() - 5);
        File dir = model.getParentFile();
        String[] names = {model.getName() + ".json", base + ".json", base + ".config.json", "config.json", "model.config.json"};
        for (String n : names) {
            File f = new File(dir, n);
            if (f.isFile()) return f;
        }
        File only = null;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".json")) {
                    if (only != null) return null; // יותר מאחד - לא מנחשים
                    only = f;
                }
            }
        }
        return only;
    }

    private void loadModel() {
        if (models.isEmpty()) { log("אין מודל. העתק קבצי onnx+json ל-" + modelDir()); return; }
        final File model = models.get(modelIdx);
        final int threads = THREADS[threadsIdx];
        if (model.length() > 150L * 1024 * 1024) {
            log("אזהרה: הקובץ גדול מ-150MB - כנראה זה לא מודל קול (אולי מודל הניקוד). ייתכן שלא ייטען.");
        }
        worker.execute(new Runnable() {
            @Override public void run() { doLoad(model, threads); }
        });
    }

    /** טעינת מודל (רץ ב-worker). מחזיר true בהצלחה. */
    private boolean doLoad(File model, int threads) {
        try {
            File cfg = findConfig(model);
            if (cfg == null) { log("לא נמצא קובץ json ליד " + model.getName()); return false; }
            PiperVoice v = PiperVoice.fromConfig(cfg);
            freeModel();
            log("טוען " + model.getName() + " עם " + threads + " תהליכונים... (יכול לקחת זמן)");
            long t0 = System.currentTimeMillis();
            long h = Native.load(model.getAbsolutePath(), threads);
            long dt = System.currentTimeMillis() - t0;
            if (h == 0) { log("שגיאה בטעינה: " + Native.lastError()); return false; }
            voice = v;
            handle = h;
            log("נטען ב-" + dt + "ms. כניסות: " + Native.inputs(h)
                    + ". קצב דגימה " + v.sampleRate + ", פונמות " + v.idMap.size()
                    + (v.skippedKeys > 0 ? " (דולגו " + v.skippedKeys + ")" : ""));
            log(memInfo());
            return true;
        } catch (Throwable t) {
            log("שגיאה: " + t);
            return false;
        }
    }

    private void freeModel() {
        if (handle != 0) {
            Native.free(handle);
            handle = 0;
            voice = null;
        }
    }

    private void loadTestText() {
        File f = new File(workDir(), "test.txt");
        try {
            input.setText(PiperVoice.readUtf8(f).trim());
            log("נטען " + f);
        } catch (IOException e) {
            log("לא ניתן לקרוא " + f + ": " + e.getMessage());
        }
    }

    // ---------- speaking ----------

    private static List<String> splitSentences(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                flush(out, cur);
                continue;
            }
            cur.append(c);
            if (c == '.' || c == '!' || c == '?') flush(out, cur);
        }
        flush(out, cur);
        return out;
    }

    private static void flush(List<String> out, StringBuilder cur) {
        String s = cur.toString().trim();
        if (s.length() > 0) out.add(s);
        cur.setLength(0);
    }

    private void speak(final String text) {
        stopPlayback();
        final int myGen = ++gen;
        stopFlag = false;
        final float speed = SPEEDS[speedIdx];
        final File autoModel = models.isEmpty() ? null : models.get(modelIdx);
        final int autoThreads = THREADS[threadsIdx];
        worker.execute(new Runnable() {
            @Override public void run() {
                if (handle == 0 || voice == null) {
                    // טעינה אוטומטית של המודל הנבחר בלחיצה על "הקרא"
                    if (autoModel == null) { log("אין מודל. העתק קבצי onnx+json ל-" + modelDir()); return; }
                    if (!doLoad(autoModel, autoThreads)) return;
                }
                final PiperVoice v = voice;
                final LinkedBlockingQueue<short[]> queue = new LinkedBlockingQueue<>();
                Thread player = new Thread(new Runnable() {
                    @Override public void run() { play(queue, v.sampleRate, myGen); }
                }, "player");
                player.start();

                List<short[]> all = new ArrayList<>();
                long synthMs = 0;
                double audioSec = 0;
                long firstAudioMs = -1;
                long start = System.currentTimeMillis();
                try {
                    for (String s : splitSentences(text)) {
                        if (stopped(myGen)) break;
                        int[] unknown = {0};
                        long[] ids = v.toIds(s, unknown);
                        long t0 = System.currentTimeMillis();
                        float[] audio = Native.synth(handle, ids, v.noiseScale, v.lengthScale * speed, v.noiseW, 0);
                        long dt = System.currentTimeMillis() - t0;
                        if (audio == null) { log("שגיאה בהקראה: " + Native.lastError()); break; }
                        if (firstAudioMs < 0) firstAudioMs = System.currentTimeMillis() - start;
                        double sec = audio.length / (double) v.sampleRate;
                        synthMs += dt;
                        audioSec += sec;
                        log(String.format(Locale.ROOT, "משפט: %d פונמות, %dms, שמע %.1fs, RTF %.2f%s",
                                ids.length, dt, sec, dt / 1000.0 / Math.max(sec, 0.01),
                                unknown[0] > 0 ? ", תווים לא מוכרים: " + unknown[0] : ""));
                        short[] pcm = toPcm(audio);
                        all.add(pcm);
                        queue.put(pcm);
                    }
                } catch (Throwable t) {
                    log("שגיאה: " + t);
                } finally {
                    try { queue.put(END); } catch (InterruptedException ignored) { }
                }
                lastPcm = concat(all);
                if (audioSec > 0) {
                    log(String.format(Locale.ROOT,
                            "סה\"כ: עיבוד %.1fs לשמע של %.1fs (RTF %.2f). שמע ראשון אחרי %dms. RTF מתחת ל-1 = מהיר מזמן אמת.",
                            synthMs / 1000.0, audioSec, synthMs / 1000.0 / audioSec, firstAudioMs));
                    log(memInfo());
                }
            }
        });
    }

    /** כמו ב-Piper: נרמול לפי השיא והמרה ל-16 ביט. */
    private static short[] toPcm(float[] audio) {
        float max = 0.01f;
        for (float f : audio) max = Math.max(max, Math.abs(f));
        float scale = 32767f / max;
        short[] out = new short[audio.length];
        for (int i = 0; i < audio.length; i++) {
            float x = audio[i] * scale;
            out[i] = (short) Math.max(-32768, Math.min(32767, x));
        }
        return out;
    }

    private static short[] concat(List<short[]> parts) {
        int n = 0;
        for (short[] p : parts) n += p.length;
        short[] out = new short[n];
        int o = 0;
        for (short[] p : parts) { System.arraycopy(p, 0, out, o, p.length); o += p.length; }
        return out;
    }

    private boolean stopped(int myGen) {
        return stopFlag || gen != myGen;
    }

    private void play(LinkedBlockingQueue<short[]> queue, int sampleRate, int myGen) {
        int min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, sampleRate, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, sampleRate), AudioTrack.MODE_STREAM);
        track = t;
        try {
            t.play();
            while (!stopped(myGen)) {
                short[] pcm = queue.take();
                if (pcm == END) break;
                for (int off = 0; off < pcm.length && !stopped(myGen); ) {
                    int n = t.write(pcm, off, Math.min(4096, pcm.length - off));
                    if (n <= 0) break;
                    off += n;
                }
            }
            if (!stopped(myGen)) {
                // לתת לסוף השמע להתנגן לפני השחרור
                Thread.sleep(Math.max(min, sampleRate) * 1000L / sampleRate);
            }
        } catch (Throwable ignored) {
        } finally {
            try { t.stop(); } catch (Throwable ignored) { }
            t.release();
            if (track == t) track = null;
        }
    }

    private void stopPlayback() {
        stopFlag = true;
        AudioTrack t = track;
        if (t != null) {
            try { t.pause(); t.flush(); } catch (Throwable ignored) { }
        }
    }

    private void saveWav() {
        final short[] pcm = lastPcm;
        final PiperVoice v = voice;
        if (pcm == null || pcm.length == 0 || v == null) { log("אין שמע לשמירה"); return; }
        File dir = modelDir();
        if (!dir.isDirectory() && !dir.mkdirs()) dir = getExternalFilesDir(null);
        File f = new File(dir, "last.wav");
        try {
            writeWav(f, pcm, v.sampleRate);
            log("נשמר: " + f);
        } catch (IOException e) {
            log("שגיאה בשמירה: " + e.getMessage());
        }
    }

    private static void writeWav(File f, short[] pcm, int sr) throws IOException {
        int dataLen = pcm.length * 2;
        byte[] h = new byte[44];
        putStr(h, 0, "RIFF"); putInt(h, 4, 36 + dataLen); putStr(h, 8, "WAVE");
        putStr(h, 12, "fmt "); putInt(h, 16, 16); putShort(h, 20, 1); putShort(h, 22, 1);
        putInt(h, 24, sr); putInt(h, 28, sr * 2); putShort(h, 32, 2); putShort(h, 34, 16);
        putStr(h, 36, "data"); putInt(h, 40, dataLen);
        byte[] data = new byte[dataLen];
        for (int i = 0; i < pcm.length; i++) {
            data[2 * i] = (byte) pcm[i];
            data[2 * i + 1] = (byte) (pcm[i] >> 8);
        }
        FileOutputStream out = new FileOutputStream(f);
        try { out.write(h); out.write(data); } finally { out.close(); }
    }

    private static void putStr(byte[] b, int o, String s) { for (int i = 0; i < 4; i++) b[o + i] = (byte) s.charAt(i); }
    private static void putInt(byte[] b, int o, int v) { for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >> (8 * i)); }
    private static void putShort(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }

    // ---------- dictation ----------

    private File asrDir() {
        File d = new File(modelDir(), "asr");
        if (d.isDirectory()) return d;
        File ext = getExternalFilesDir(null);
        return ext != null ? new File(ext, "asr") : d;
    }

    private void setDictateLabel(final String s) {
        runOnUiThread(new Runnable() {
            @Override public void run() { dictateBtn.setText(s); }
        });
    }

    private void showAsr(final String s) {
        runOnUiThread(new Runnable() {
            @Override public void run() { asrText.setText(s); }
        });
    }

    /** טוען את מודל הדיבור בפעם הראשונה, ומאפס את הזרם בפעמים הבאות (רץ ב-asrWorker). */
    private boolean ensureAsr() {
        if (asrHandle != 0) {
            if (Native.asrReset(asrHandle)) return true;
            log("שגיאה באיפוס: " + Native.asrError());
            return false;
        }
        File dir = asrDir();
        String[] need = {"encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"};
        for (String n : need) {
            if (!new File(dir, n).isFile()) { log("חסר " + n + " בתיקייה " + dir); return false; }
        }
        try {
            asrTokens = AsrTokens.load(new File(dir, "tokens.txt"));
        } catch (Throwable t) {
            log("שגיאה בקריאת tokens.txt: " + t);
            return false;
        }
        int threads = THREADS[threadsIdx];
        log("טוען מודל דיבור עם " + threads + " תהליכונים...");
        long t0 = System.currentTimeMillis();
        long h = Native.asrLoad(dir.getAbsolutePath(), threads);
        long dt = System.currentTimeMillis() - t0;
        if (h == 0) { log("שגיאה בטעינת מודל הדיבור: " + Native.asrError()); return false; }
        asrHandle = h;
        log("מודל הדיבור נטען ב-" + dt + "ms (" + asrTokens.size() + " טוקנים)");
        log(memInfo());
        return true;
    }

    private void toggleDictation() {
        if (recording) {
            recordStopMs = System.currentTimeMillis();
            recording = false;
            dictateBtn.setText("הכתבה: מעבד...");
            return;
        }
        recording = true;
        dictateBtn.setText("הכתבה: טוען...");
        asrText.setText("");
        asrWorker.execute(new Runnable() {
            @Override public void run() { dictate(); }
        });
    }

    /** הקלטה מהמיקרופון ותמלול תוך כדי דיבור (רץ ב-asrWorker). */
    private void dictate() {
        if (!ensureAsr() || !recording) {
            recording = false;
            setDictateLabel("הכתבה: התחל");
            return;
        }
        final LinkedBlockingQueue<short[]> q = new LinkedBlockingQueue<>();
        int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec = null;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 16000 * 2 * 2));
        } catch (Throwable t) {
            log("שגיאה בפתיחת המיקרופון: " + t);
        }
        if (rec == null || rec.getState() != AudioRecord.STATE_INITIALIZED) {
            log("לא ניתן לפתוח את המיקרופון (אין הרשאה או שהוא תפוס)");
            if (rec != null) rec.release();
            recording = false;
            setDictateLabel("הכתבה: התחל");
            return;
        }
        final AudioRecord r = rec;
        // המיקרופון בתהליכון נפרד, כדי שעיבוד איטי לא יגרום לאובדן שמע
        Thread mic = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    r.startRecording();
                    while (recording) {
                        short[] buf = new short[1600]; // 0.1 שניה
                        int n = r.read(buf, 0, buf.length);
                        if (n < 0) { log("שגיאת קריאה מהמיקרופון: " + n); break; }
                        if (n > 0) q.put(n == buf.length ? buf : Arrays.copyOf(buf, n));
                    }
                } catch (Throwable t) {
                    log("שגיאת מיקרופון: " + t);
                } finally {
                    try { r.stop(); } catch (Throwable ignored) { }
                    r.release();
                    try { q.put(END); } catch (InterruptedException ignored) { }
                }
            }
        }, "mic");
        setDictateLabel("הכתבה: עצור (מקשיב...)");
        log("מקשיב - דבר עכשיו");
        mic.start();
        processStream(q, true);
    }

    /** מתמלל את Hakarian/asr/test.wav (16kHz מונו) במהירות המרבית - למדידה חוזרת בלי מיקרופון. */
    private void transcribeFile() {
        if (recording) {
            log("ההכתבה עדיין מקליטה - קודם לחץ על \"הכתבה: עצור\"");
            return;
        }
        asrText.setText("");
        asrWorker.execute(new Runnable() {
            @Override public void run() {
                if (!ensureAsr()) return;
                File f = new File(asrDir(), "test.wav");
                short[] pcm;
                int[] sr = {0};
                try {
                    pcm = AsrTokens.readWav16(f, sr);
                } catch (IOException e) {
                    log("לא ניתן לקרוא " + f + ": " + e.getMessage());
                    return;
                }
                if (pcm == null || sr[0] != 16000) {
                    log(f.getName() + " חייב להיות WAV מונו, 16 ביט, 16kHz");
                    return;
                }
                LinkedBlockingQueue<short[]> q = new LinkedBlockingQueue<>();
                for (int i = 0; i < pcm.length; i += 1600) {
                    q.add(Arrays.copyOfRange(pcm, i, Math.min(pcm.length, i + 1600)));
                }
                q.add(END);
                log(String.format(Locale.ROOT, "מתמלל %s (%.1fs)", f.getName(), pcm.length / 16000.0));
                processStream(q, false);
            }
        });
    }

    /** מזין את השמע למודל, מציג טקסט חלקי ומדווח זמנים (רץ ב-asrWorker). */
    private void processStream(LinkedBlockingQueue<short[]> q, boolean live) {
        List<short[]> all = new ArrayList<>();
        int shown = -1;
        long start = System.currentTimeMillis();
        try {
            while (true) {
                short[] pcm = q.take();
                boolean fin = pcm == END;
                if (!fin) all.add(pcm);
                if (!Native.asrAccept(asrHandle, fin ? null : pcm, fin ? 0 : pcm.length, fin)) {
                    log("שגיאה בזיהוי: " + Native.asrError());
                    break;
                }
                int[] toks = Native.asrTokens(asrHandle);
                if (toks.length != shown) {
                    shown = toks.length;
                    showAsr(asrTokens.text(toks));
                }
                if (fin) break;
            }
        } catch (Throwable t) {
            log("שגיאה: " + t);
        }
        // אם יצאנו בשגיאה בזמן הקלטה - לעצור את המיקרופון
        recording = false;
        long end = System.currentTimeMillis();
        short[] pcm = concat(all);
        String text = asrTokens.text(Native.asrTokens(asrHandle));
        long[] st = Native.asrStats(asrHandle);
        double audioSec = pcm.length / 16000.0;
        long compute = st[1] + st[2] + st[4];
        showAsr(text);
        log("זוהה: \"" + text + "\"");
        log(String.format(Locale.ROOT,
                "הכתבה: שמע %.1fs, %d חלונות, encoder %dms, פענוח %dms, מאפיינים %dms, החלון הארוך %dms, RTF %.2f (כולל 1.5s ריפוד; מתחת ל-1 = עומד בקצב)",
                audioSec, st[0], st[1], st[2], st[4], st[3], compute / 1000.0 / Math.max(audioSec + 1.5, 0.01)));
        if (live) log("מסיום הדיבור (לחיצה על עצור) עד טקסט סופי: " + (end - recordStopMs) + "ms");
        else log("זמן כולל: " + (end - start) + "ms");
        log(memInfo());
        if (live && pcm.length > 0) {
            File dir = asrDir();
            if (dir.isDirectory() || dir.mkdirs()) {
                try {
                    writeWav(new File(dir, "last_rec.wav"), pcm, 16000);
                    log("ההקלטה נשמרה: asr/last_rec.wav");
                } catch (IOException e) {
                    log("שגיאה בשמירת ההקלטה: " + e.getMessage());
                }
            }
        }
        setDictateLabel("הכתבה: התחל");
    }

    // ---------- diagnostics ----------

    private String memInfo() {
        Debug.MemoryInfo mi = new Debug.MemoryInfo();
        Debug.getMemoryInfo(mi);
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo sys = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(sys);
        return "זיכרון: האפליקציה " + (mi.getTotalPss() / 1024) + "MB, פנוי במכשיר "
                + (sys.availMem / (1024 * 1024)) + "MB מתוך " + (sys.totalMem / (1024 * 1024)) + "MB";
    }

    private String deviceInfo() {
        return "מכשיר: " + Build.MANUFACTURER + " " + Build.MODEL + ", אנדרואיד " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + "), ליבות: " + Runtime.getRuntime().availableProcessors()
                + ", ABI: " + Build.CPU_ABI;
    }
}
