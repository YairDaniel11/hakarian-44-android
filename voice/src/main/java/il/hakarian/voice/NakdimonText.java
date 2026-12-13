package il.hakarian.voice;

/**
 * הטבלאות של Nakdimon (ניקוד אוטומטי) - קידוד הטקסט לכניסת המודל והרכבת הניקוד מהפלט.
 * המודל עצמו (nakdimon.onnx, כ-21MB) רץ ב-ONNX Runtime דרך JNI (ראו NakdimonOrt באפליקציה).
 *
 * <p>Nakdimon: Copyright 2022 Elazar Gershuni, MIT license, https://github.com/elazarg/nakdimon .
 * הטבלאות וסדר ההרכבה כאן לפי nakdimon/hebrew.py ו-nakdimon/dataset.py, כפי שהם מופיעים גם
 * ב-piper_tts/hebrew של piper1-gpl (גרסת ה-ONNX שם מקבלת את מזהי התווים כ-float).
 *
 * <p>מבנה המודל (נבדק על הקובץ): כניסה input_1 float [1,n]; יציאות N [1,n,16], D [1,n,3], S [1,n,4].
 */
public final class NakdimonText {
    private NakdimonText() {}

    static final char RAFE = '\u05BF';

    /** מחלקות הניקוד (ראש N): ריק, רפה, U+05B0..U+05BC, ושוב פתח - כמו במקור. */
    static final String[] NIQQUD = new String[16];
    static final String[] DAGESH = {"", String.valueOf(RAFE), "\u05BC"};
    static final String[] SIN = {"", String.valueOf(RAFE), "\u05C1", "\u05C2"};

    /** אלפבית הכניסה: ריק, H O 5, סימני פיסוק, ואז U+05D0..U+05EA (כולל הסופיות במקומן). */
    static final String VALID = " !\"'(),-.:;?";
    private static final int FIRST_VALID = 4; // "" H O 5
    private static final int FIRST_LETTER = FIRST_VALID + 12;

    static {
        NIQQUD[0] = "";
        NIQQUD[1] = String.valueOf(RAFE);
        for (int c = 0x05B0; c <= 0x05BC; c++) NIQQUD[2 + c - 0x05B0] = String.valueOf((char) c);
        NIQQUD[15] = "\u05B7";
    }

    static final int ID_H = 1, ID_O = 2, ID_DIGIT = 3;

    /** מזהה הכניסה של תו אחד (אחרי נרמול). */
    static int id(char c) {
        int v = VALID.indexOf(c);
        if (v >= 0) return FIRST_VALID + v;
        // אותיות סופיות הן חלק מהאלפבית (במקור הבדיקה "תו תקין" באה לפני המרת סופיות, כך שהן נשארות)
        if (c >= 'א' && c <= 'ת') return FIRST_LETTER + (c - 'א');
        switch (c) {
            case '\n': case '\t': return FIRST_VALID; // רווח
            case '\u05BE': case '‒': case '–': case '—': case '―': case '−': return FIRST_VALID + VALID.indexOf('-');
            case '[': return FIRST_VALID + VALID.indexOf('(');
            case ']': return FIRST_VALID + VALID.indexOf(')');
            case '´': case '‘': case '’': return FIRST_VALID + VALID.indexOf('\'');
            case '“': case '”': case '\u05F4': return FIRST_VALID + VALID.indexOf('"');
            case '…': return FIRST_VALID + VALID.indexOf(',');
            case 'ײ': case 'װ': case 'ױ': return ID_H;
            default: return Character.isDigit(c) ? ID_DIGIT : ID_O;
        }
    }

    /** מסיר ניקוד קיים, כמו במקור: כל התווים U+05B0..U+05C7 (כולל מקף עליון). */
    public static String strip(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '\u05B0' || c > '\u05C7') sb.append(c);
        }
        return sb.toString();
    }

    /** כניסת המודל לטקסט שכבר עבר strip. */
    public static float[] encode(String bare) {
        float[] ids = new float[bare.length()];
        for (int i = 0; i < ids.length; i++) ids[i] = id(bare.charAt(i));
        return ids;
    }

    static boolean canDagesh(char c) { return "בגדהוזטיכלמנספצקשתךף".indexOf(c) >= 0; }

    static boolean canSin(char c) { return c == 'ש'; }

    static boolean canNiqqud(char c) { return "אבגדהוזחטיכלמנסעפצקרשתךן".indexOf(c) >= 0; }

    /**
     * מרכיב את הטקסט המנוקד מהמחלקות שהמודל בחר (argmax לכל תו).
     * הסדר כמו במקור: דגש, שין/שין שמאלית, ניקוד; בלי נרמול NFC.
     */
    public static String decode(String bare, int[] niqqud, int[] dagesh, int[] sin) {
        StringBuilder sb = new StringBuilder(bare.length() * 3);
        for (int i = 0; i < bare.length(); i++) {
            char c = bare.charAt(i);
            sb.append(c);
            if (canDagesh(c)) sb.append(DAGESH[clamp(dagesh[i], DAGESH.length)]);
            if (canSin(c)) sb.append(SIN[clamp(sin[i], SIN.length)]);
            if (canNiqqud(c)) sb.append(NIQQUD[clamp(niqqud[i], NIQQUD.length)]);
        }
        String s = sb.toString();
        return s.indexOf(RAFE) >= 0 ? s.replace(String.valueOf(RAFE), "") : s;
    }

    private static int clamp(int v, int n) { return v < 0 ? 0 : v >= n ? 0 : v; }

    /** argmax לאורך הציר האחרון של פלט [n, k] שטוח. */
    public static int[] argmax(float[] flat, int n, int k) {
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            int best = 0;
            float bv = flat[i * k];
            for (int j = 1; j < k; j++) {
                float v = flat[i * k + j];
                if (v > bv) { bv = v; best = j; }
            }
            out[i] = best;
        }
        return out;
    }

    /** הרצת המודל: מקבל מזהי כניסה ומחזיר argmax של שלושת הראשים (N, D, S) - כל אחד באורך n. */
    public interface Model {
        int[][] run(float[] ids);
    }

    /** ניקוד מלא של טקסט (מסיר ניקוד קיים קודם). מחזיר את הטקסט כמו שהוא אם אין מודל או שהריצה נכשלה. */
    public static String diacritize(Model model, String text) {
        String bare = strip(text);
        if (model == null || bare.isEmpty()) return bare;
        int[][] r = model.run(encode(bare));
        if (r == null || r.length != 3) return bare;
        return decode(bare, r[0], r[1], r[2]);
    }
}
