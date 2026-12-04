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

    static native String lastError();

    static native void free(long handle);
}
