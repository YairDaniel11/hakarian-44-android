package il.hakarian.voice;

/**
 * הקראה במנוע אחר כשאין שמע מהבנק, מהמטמון או מהמנוע שלנו - למשל TextToSpeech של המערכת ("אהרון").
 * באפליקציה הראשית זה העטיפה של Speaker הקיים.
 */
public interface Fallback {
    /** מקריא משפט וחוזר רק כשסיים (או כשנקרא stop). */
    void speakBlocking(String sentence) throws InterruptedException;

    void stop();
}
