package il.hakarian.voice;

import android.content.Context;

import java.io.IOException;

/** פותח את הקול דרך ה-Factory שהאפליקציה רשמה, ומריץ את {@link Precache}. */
final class PrecacheRunner {
    private PrecacheRunner() {}

    static Precache.Result run(final Context context, final Precache.Condition extra) throws IOException {
        PrecacheScheduler.Factory f = PrecacheScheduler.factory();
        if (f == null) return new Precache.Result();
        VoiceStack voice = f.open(context);
        return Precache.run(PrecacheScheduler.texts(context), voice, new Precache.Condition() {
            @Override public boolean keepGoing() {
                return (extra == null || extra.keepGoing()) && PrecacheScheduler.goodTime(context);
            }
        });
    }
}
