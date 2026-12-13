package il.hakarian.voice;

/** יעד השמעה של PCM מונו 16 ביט. באנדרואיד: {@link PcmPlayer}; בבדיקות: מימוש מדומה. */
public interface AudioSink {
    /** תחילת הקראה חדשה: מבטל את מצב העצירה של stop() הקודם. */
    void begin();

    /** כותב שמע (חוסם עד שנכנס לחוצץ). מחזיר false אם נעצר באמצע. החלפת קצב דגימה מותרת בין קריאות. */
    boolean write(short[] pcm, int sampleRate) throws InterruptedException;

    /** מחכה שכל מה שנכתב יושמע. מחזיר false אם נעצר. */
    boolean drain() throws InterruptedException;

    /** עוצר מיד ומרוקן את החוצץ. אפשר לקרוא מכל תהליכון. */
    void stop();

    void release();
}
