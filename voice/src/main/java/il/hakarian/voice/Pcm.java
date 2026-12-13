package il.hakarian.voice;

import java.util.List;

/** כלים לשמע 16 ביט מונו: חיבור עם מעבר רך, שקט, חיתוך שקט, המרה מ-float. */
public final class Pcm {
    private Pcm() {}

    public static short[] silence(int sampleRate, int ms) {
        return new short[Math.max(0, sampleRate * ms / 1000)];
    }

    /** float [-1,1] (פלט Piper) ל-16 ביט, עם הגבלה. */
    public static short[] fromFloat(float[] a) {
        short[] out = new short[a.length];
        for (int i = 0; i < a.length; i++) {
            float v = a[i] * 32767f;
            if (v > 32767f) v = 32767f;
            else if (v < -32768f) v = -32768f;
            out[i] = (short) v;
        }
        return out;
    }

    /**
     * מחבר קטעים. בין שני קטעי דיבור צמודים (speech=true) יש חפיפה של fadeMs עם מעבר ליניארי;
     * קטע שקט (speech=false) מחובר כמו שהוא, בלי חפיפה.
     */
    public static short[] join(List<short[]> parts, List<Boolean> speech, int sampleRate, int fadeMs) {
        int fade = sampleRate * fadeMs / 1000;
        int total = 0;
        for (short[] p : parts) total += p.length;
        short[] out = new short[total];
        int pos = 0;
        boolean prevSpeech = false;
        for (int k = 0; k < parts.size(); k++) {
            short[] p = parts.get(k);
            boolean sp = speech.get(k);
            int ov = 0;
            if (sp && prevSpeech) ov = Math.min(fade, Math.min(p.length / 2, pos));
            int start = pos - ov;
            for (int i = 0; i < ov; i++) {
                float t = (i + 0.5f) / ov;
                int v = Math.round(out[start + i] * (1f - t) + p[i] * t);
                out[start + i] = clip(v);
            }
            System.arraycopy(p, ov, out, pos, p.length - ov);
            pos += p.length - ov;
            prevSpeech = sp;
        }
        if (pos == out.length) return out;
        short[] r = new short[pos];
        System.arraycopy(out, 0, r, 0, pos);
        return r;
    }

    private static short clip(int v) {
        return (short) (v > 32767 ? 32767 : v < -32768 ? -32768 : v);
    }

    /**
     * חותך שקט מההתחלה ומהסוף (סף יחסי לשיא), משאיר padMs.
     * משמש בבניית הבנק ובסינתזה, כדי שהחיבור יישמע רציף.
     */
    public static short[] trim(short[] a, int sampleRate, float thresholdRatio, int padMs) {
        int peak = 0;
        for (short s : a) peak = Math.max(peak, Math.abs(s));
        if (peak == 0) return new short[0];
        int th = Math.max(1, (int) (peak * thresholdRatio));
        int win = Math.max(1, sampleRate / 100); // 10ms
        int first = -1, last = -1;
        for (int i = 0; i + win <= a.length; i += win) {
            int m = 0;
            for (int j = i; j < i + win; j++) m = Math.max(m, Math.abs(a[j]));
            if (m >= th) {
                if (first < 0) first = i;
                last = i + win;
            }
        }
        if (first < 0) return new short[0];
        int pad = sampleRate * padMs / 1000;
        int s = Math.max(0, first - pad), e = Math.min(a.length, last + pad);
        short[] r = new short[e - s];
        System.arraycopy(a, s, r, 0, r.length);
        return r;
    }

    /** דגימה מחדש ליניארית (מספיק לדיבור; משמש רק כששני קולות בקצב שונה). */
    public static short[] resample(short[] a, int from, int to) {
        if (from == to || a.length == 0) return a;
        int n = (int) ((long) a.length * to / from);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double src = (double) i * from / to;
            int i0 = (int) src;
            int i1 = Math.min(i0 + 1, a.length - 1);
            double f = src - i0;
            out[i] = (short) Math.round(a[i0] * (1 - f) + a[i1] * f);
        }
        return out;
    }
}
