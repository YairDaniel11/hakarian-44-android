package il.hakarian.lite;

import il.hakarian.voice.HebrewG2P;
import il.hakarian.voice.NakdimonText;
import il.hakarian.voice.Pcm;
import il.hakarian.voice.Synth;

import java.io.Closeable;
import java.io.File;

/**
 * קול Piper על המכשיר כ-{@link Synth} של ספריית הקול:
 * טקסט בלי ניקוד → Nakdimon → {@link HebrewG2P} → מזהי פונמות → ONNX → PCM.
 * הקול צריך להיות מאומן על אותה המרה להגייה (ראו training/). קול saspeech-medium הקיים אומן
 * על המרה אחרת, אז איתו האיכות עלולה להיות פחותה.
 */
final class PiperSynth implements Synth, Closeable {
    /** גרסת ההמרה להגייה. משנים כשמשנים את HebrewG2P, כדי שהמטמון הישן לא ישמש. */
    static final String G2P_VERSION = "g2p1";

    private final PiperVoice voice;
    private final String modelName;
    private final NakdimonText.Model nakdimon;
    private long handle;
    private volatile float lengthScale;

    private PiperSynth(PiperVoice voice, String modelName, long handle, NakdimonText.Model nakdimon) {
        this.voice = voice;
        this.modelName = modelName;
        this.handle = handle;
        this.nakdimon = nakdimon;
        this.lengthScale = voice.lengthScale;
    }

    /** onnx ולידו onnx.json. nakdimon יכול להיות null (אז רק טקסט מנוקד יוגה נכון). */
    static PiperSynth load(File onnx, int threads, NakdimonText.Model nakdimon) throws Exception {
        File cfg = new File(onnx.getPath() + ".json");
        PiperVoice v = PiperVoice.fromConfig(cfg);
        long h = Native.load(onnx.getAbsolutePath(), threads);
        if (h == 0) throw new IllegalStateException("טעינת הקול נכשלה: " + Native.lastError());
        return new PiperSynth(v, onnx.getName(), h, nakdimon);
    }

    @Override
    public String voiceId() {
        return modelName + "|" + G2P_VERSION + "|" + lengthScale;
    }

    @Override
    public int sampleRate() {
        return voice.sampleRate;
    }

    /** קצב הדיבור הבסיסי (גדול מ-1 = לאט). משנה גם את מפתח המטמון. */
    void setLengthScale(float s) {
        lengthScale = s;
    }

    @Override
    public short[] synth(String text) {
        return synth(text, 1f);
    }

    /** lengthMul: מכפיל לקצב (למשל לפי קצב הדיבור שביקשה אפליקציה אחרת). */
    synchronized short[] synth(String text, float lengthMul) {
        if (handle == 0) return null;
        String dotted = hasNiqqud(text) || nakdimon == null ? text : NakdimonText.diacritize(nakdimon, text);
        String ipa = HebrewG2P.phonemize(dotted);
        if (ipa.trim().isEmpty()) return null;
        int[] unknown = new int[1];
        long[] ids = voice.toIds(ipa, unknown);
        float[] audio = Native.synth(handle, ids, voice.noiseScale, lengthScale * lengthMul, voice.noiseW, 0);
        return audio == null ? null : Pcm.fromFloat(scaled(audio));
    }

    /** שיא בכ-3dB מתחת למקסימום, כמו בבנק המשפטים (build_bank.py), כדי שהעוצמה תתאים בחיבור. */
    static float[] scaled(float[] a) {
        float max = 0.01f;
        for (float f : a) max = Math.max(max, Math.abs(f));
        float g = 0.7f / max;
        for (int i = 0; i < a.length; i++) a[i] *= g;
        return a;
    }

    static boolean hasNiqqud(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'ְ' && c <= 'ׇ' && c != '־') return true;
        }
        return false;
    }

    @Override
    public synchronized void close() {
        if (handle != 0) {
            Native.free(handle);
            handle = 0;
        }
    }
}
