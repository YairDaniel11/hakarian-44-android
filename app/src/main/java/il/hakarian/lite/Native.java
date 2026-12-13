package il.hakarian.lite;

/** קריאות לספרייה הנייטיבית (hakarian_jni.cpp). */
final class Native {
    private Native() {}

    static {
        // באנדרואיד מתחת ל-6.0 המקשר לא מוצא תלויות בתיקיית הספריות של האפליקציה,
        // לכן טוענים קודם את onnxruntime ורק אחר כך את הספרייה שלנו.
        System.loadLibrary("onnxruntime");
        System.loadLibrary("hakarian");
    }

    /** מחזיר מזהה מודל, או 0 בשגיאה (ראו lastError). */
    static native long load(String path, int threads);

    static native String inputs(long handle);

    /** מחזיר דגימות שמע (float), או null בשגיאה. */
    static native float[] synth(long handle, long[] ids, float noise, float length, float noiseW, int sid);

    /** ניקוד: מזהי תווים (NakdimonText.encode) -> argmax של N, D, S ברצף (3n ערכים), או null בשגיאה. */
    static native int[] nakdimon(long handle, float[] ids);

    static native String lastError();

    static native void free(long handle);

    // ---------- זיהוי דיבור (asr_jni.cpp) ----------

    /** טוען encoder/decoder/joiner .int8.onnx מהתיקייה. מחזיר מזהה, או 0 בשגיאה (ראו asrError). */
    static native long asrLoad(String dir, int threads);

    static native boolean asrReset(long handle);

    /** מוסיף n דגימות 16kHz; finished=true מסיים את הזרם. false = שגיאה. */
    static native boolean asrAccept(long handle, short[] pcm, int n, boolean finished);

    static native int[] asrTokens(long handle);

    /** {חלונות, ms encoder, ms פענוח, ms חלון מקסימלי, ms מאפיינים, דגימות} */
    static native long[] asrStats(long handle);

    static native String asrError();

    static native void asrFree(long handle);
}
