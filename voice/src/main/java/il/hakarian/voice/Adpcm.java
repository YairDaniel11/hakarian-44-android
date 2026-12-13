package il.hakarian.voice;

/**
 * IMA ADPCM (4 ביט לדגימה): דחיסה פי 4 של שמע 16 ביט, פענוח פשוט ומהיר ב-Java.
 * משמש לבנק המשפטים ולמטמון. הפורמט של כל קטע:
 * [מנבא התחלתי int16 LE][אינדקס צעד uint8][שמור uint8][ceil(n/2) בתים, הניבל הנמוך קודם].
 * המימוש זהה למימוש ב-tools/phrasebank/ima_adpcm.py (נבדק בבדיקת יחידה על קובץ שנוצר שם).
 */
public final class Adpcm {
    private Adpcm() {}

    static final int HEADER = 4;

    private static final int[] INDEX_TABLE = {-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8};

    private static final int[] STEP_TABLE = {
            7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
            50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
            337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
            2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
            15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767};

    /** גודל הקטע המקודד בבתים, כולל הכותרת. */
    public static int encodedSize(int samples) {
        return HEADER + (samples + 1) / 2;
    }

    public static byte[] encode(short[] pcm) {
        return encode(pcm, 0, pcm.length);
    }

    public static byte[] encode(short[] pcm, int off, int n) {
        byte[] out = new byte[encodedSize(n)];
        int pred = n > 0 ? pcm[off] : 0;
        int index = 0;
        out[0] = (byte) pred;
        out[1] = (byte) (pred >> 8);
        out[2] = (byte) index;
        out[3] = 0;
        for (int i = 0; i < n; i++) {
            int step = STEP_TABLE[index];
            int diff = pcm[off + i] - pred;
            int code = 0;
            if (diff < 0) {
                code = 8;
                diff = -diff;
            }
            int delta = step >> 3;
            if (diff >= step) { code |= 4; diff -= step; delta += step; }
            step >>= 1;
            if (diff >= step) { code |= 2; diff -= step; delta += step; }
            step >>= 1;
            if (diff >= step) { code |= 1; delta += step; }
            pred += (code & 8) != 0 ? -delta : delta;
            if (pred > 32767) pred = 32767;
            else if (pred < -32768) pred = -32768;
            index += INDEX_TABLE[code];
            if (index < 0) index = 0;
            else if (index > 88) index = 88;
            int b = HEADER + (i >> 1);
            if ((i & 1) == 0) out[b] = (byte) code;
            else out[b] |= (byte) (code << 4);
        }
        return out;
    }

    /** מפענח n דגימות מקטע שמתחיל ב-off. */
    public static short[] decode(byte[] in, int off, int n) {
        short[] out = new short[n];
        decodeInto(in, off, n, out, 0);
        return out;
    }

    static void decodeInto(byte[] in, int off, int n, short[] out, int outOff) {
        int pred = (short) ((in[off] & 0xff) | (in[off + 1] << 8));
        int index = in[off + 2] & 0xff;
        if (index > 88) index = 88;
        for (int i = 0; i < n; i++) {
            int b = in[off + HEADER + (i >> 1)] & 0xff;
            int code = (i & 1) == 0 ? b & 0x0f : b >> 4;
            int step = STEP_TABLE[index];
            int delta = step >> 3;
            if ((code & 4) != 0) delta += step;
            if ((code & 2) != 0) delta += step >> 1;
            if ((code & 1) != 0) delta += step >> 2;
            pred += (code & 8) != 0 ? -delta : delta;
            if (pred > 32767) pred = 32767;
            else if (pred < -32768) pred = -32768;
            index += INDEX_TABLE[code];
            if (index < 0) index = 0;
            else if (index > 88) index = 88;
            out[outOff + i] = (short) pred;
        }
    }
}
