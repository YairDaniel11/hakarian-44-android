package il.hakarian.voice;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * הכנה מראש: מסנתז למטמון משפטים שצפויים להיאמר (זמני היום של מחר, פרשת השבוע, התאריך...),
 * כדי שבזמן אמת הם יושמעו מיד. רץ כשהמכשיר בטעינה והמסך כבוי (ראו PrecacheService / PrecacheJob).
 * מדלג על משפטים שמכוסים בבנק או כבר במטמון.
 */
public final class Precache {
    private Precache() {}

    public interface Condition {
        /** false כשצריך להפסיק (נותק מהטעינה, המסך נדלק, ביטול). נבדק לפני כל משפט. */
        boolean keepGoing();
    }

    /** תוצאה: כמה סונתזו, כמה כבר היו מוכנים, כמה נכשלו. */
    public static final class Result {
        public int synthesized, alreadyReady, failed;
        public boolean stoppedEarly;

        @Override public String toString() {
            return "synthesized=" + synthesized + " ready=" + alreadyReady + " failed=" + failed
                    + (stoppedEarly ? " (stopped)" : "");
        }
    }

    public static Result run(Iterable<String> texts, VoiceStack voice, Condition condition) {
        Result r = new Result();
        if (voice.synth == null || voice.cache == null) return r;
        Set<String> seen = new LinkedHashSet<>();
        for (String text : texts) {
            for (String s : Sentences.split(text, 0)) {
                if (!seen.add(HebrewSpeech.key(s))) continue;
                if (condition != null && !condition.keepGoing()) {
                    r.stoppedEarly = true;
                    return r;
                }
                if (voice.isReady(s)) {
                    r.alreadyReady++;
                    continue;
                }
                if (voice.synthesize(s, null)) r.synthesized++;
                else r.failed++;
            }
        }
        return r;
    }
}
