package il.hakarian.lite;

import android.app.Application;

/** רושם את ההכנה הלילית, כדי שתעבוד גם כשהתהליך עולה רק בשבילה. */
public final class HakarianApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        VoiceHolder.registerPrecache();
    }
}
