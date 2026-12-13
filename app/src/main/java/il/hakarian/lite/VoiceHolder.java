package il.hakarian.lite;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import il.hakarian.voice.PhraseBank;
import il.hakarian.voice.PrecacheScheduler;
import il.hakarian.voice.SpeechCache;
import il.hakarian.voice.VoiceStack;

import java.io.File;
import java.io.IOException;

/**
 * מופע יחיד של הבנק, המטמון והמנוע לכל התהליך: שירות ה-TTS, ההכנה הלילית והמסך הראשי.
 * שני עותקים של המודל לא ייכנסו ב-512MB.
 *
 * קבצים (בתיקייה Hakarian/voice בכרטיס):
 *   voice.onnx + voice.onnx.json  - קול Piper
 *   nakdimon.onnx                 - מודל הניקוד
 *   bank.bin                      - בנק המשפטים (tools/phrasebank)
 * המטמון נשמר בזיכרון הפנימי של האפליקציה (tts-cache), עד 40MB.
 */
final class VoiceHolder {
    private static final String TAG = "Hakarian";
    static final long CACHE_BYTES = 40L * 1024 * 1024;
    static final int THREADS = 2;

    private static VoiceStack stack;
    private static PiperSynth synth;
    private static NakdimonOrt nakdimon;
    private static PhraseBank bank;
    private static String problem = "";

    private VoiceHolder() {}

    static File voiceDir() {
        return new File(Environment.getExternalStorageDirectory(), "Hakarian/voice");
    }

    /** טוען בפעם הראשונה (איטי - לא בתהליכון הראשי). מה שחסר נשאר null; הבעיה נשמרת ב-problem(). */
    static synchronized VoiceStack get(Context context) {
        if (stack != null) return stack;
        File dir = voiceDir();
        StringBuilder err = new StringBuilder();
        try {
            File b = new File(dir, "bank.bin");
            if (b.isFile()) bank = PhraseBank.open(b);
        } catch (IOException e) {
            err.append("בנק: ").append(e.getMessage()).append(". ");
        }
        nakdimon = NakdimonOrt.load(new File(dir, "nakdimon.onnx"), THREADS);
        if (nakdimon == null) err.append("אין מודל ניקוד. ");
        try {
            File v = new File(dir, "voice.onnx");
            if (v.isFile()) synth = PiperSynth.load(v, THREADS, nakdimon);
            else err.append("אין קול. ");
        } catch (Exception e) {
            err.append("קול: ").append(e.getMessage()).append(". ");
        }
        SpeechCache cache = new SpeechCache(new File(context.getFilesDir(), "tts-cache"), CACHE_BYTES);
        problem = err.toString().trim();
        if (!problem.isEmpty()) Log.w(TAG, problem);
        stack = new VoiceStack(bank, cache, synth);
        return stack;
    }

    static synchronized PiperSynth synth() {
        return synth;
    }

    static synchronized String problem() {
        return problem;
    }

    /** יש קול או בנק - כלומר שירות ה-TTS יכול לדבר משהו. */
    static boolean hasFiles() {
        File dir = voiceDir();
        return new File(dir, "voice.onnx").isFile() || new File(dir, "bank.bin").isFile();
    }

    /** ההכנה הלילית משתמשת באותו מופע. */
    static void registerPrecache() {
        PrecacheScheduler.setFactory(new PrecacheScheduler.Factory() {
            @Override public VoiceStack open(Context context) {
                return get(context);
            }
        });
    }

    /** משחרר את הזיכרון של המודלים (למשל כשהמערכת מבקשת). הטעינה הבאה תהיה איטית. */
    static synchronized void release() {
        if (synth != null) synth.close();
        if (nakdimon != null) nakdimon.close();
        if (bank != null) {
            try { bank.close(); } catch (IOException ignored) { }
        }
        synth = null;
        nakdimon = null;
        bank = null;
        stack = null;
    }
}
