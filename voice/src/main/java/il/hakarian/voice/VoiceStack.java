package il.hakarian.voice;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * סדר המקורות לשמע של משפט: בנק המשפטים, אחר כך המטמון, אחר כך המנוע.
 * משותף ל-{@link Narrator} (בזמן אמת) ול-{@link Precache} (בלילה), כדי ששניהם ייצרו ויחפשו בדיוק אותו דבר.
 * כל אחד מהשלושה יכול להיות null.
 */
public final class VoiceStack {
    /** אורך המקטע הראשון בזרימה: קצר, כדי שהשמע יתחיל מהר. */
    public static final int FIRST_CHUNK = 60;
    public static final int CHUNK = 140;

    public final PhraseBank bank;
    public final SpeechCache cache;
    public final Synth synth;

    public VoiceStack(PhraseBank bank, SpeechCache cache, Synth synth) {
        this.bank = bank;
        this.cache = cache;
        this.synth = synth;
    }

    /** שמע מוכן (בנק או מטמון) או null. out[0] = קצב דגימה. */
    public short[] ready(String sentence, int[] out) {
        if (bank != null) {
            try {
                short[] a = bank.render(HebrewSpeech.words(sentence));
                if (a != null) {
                    out[0] = bank.sampleRate();
                    return a;
                }
            } catch (IOException ignored) {
                // קובץ בנק פגום: ממשיכים למטמון
            }
        }
        if (cache != null && synth != null) {
            return cache.get(synth.voiceId(), sentence, out);
        }
        return null;
    }

    public boolean isReady(String sentence) {
        if (bank != null && bank.plan(HebrewSpeech.words(sentence)) != null) return true;
        return cache != null && synth != null && cache.has(synth.voiceId(), sentence);
    }

    /** מקבל כל מקטע מיד כשהוא מוכן (לזרימה). מחזיר false כדי לעצור. */
    public interface ChunkSink {
        boolean chunk(short[] pcm, int sampleRate);
    }

    /**
     * מסנתז משפט במקטעים, מעביר כל מקטע ל-sink מיד, ובסוף שומר את כל המשפט במטמון.
     * מחזיר false אם אין מנוע, המנוע נכשל, או שה-sink ביקש לעצור (אז לא נשמר כלום).
     */
    public boolean synthesize(String sentence, ChunkSink sink) {
        if (synth == null) return false;
        List<String> chunks = Sentences.chunks(HebrewSpeech.spoken(sentence), FIRST_CHUNK, CHUNK);
        if (chunks.isEmpty()) return false;
        List<short[]> parts = new ArrayList<>();
        int rate = synth.sampleRate();
        for (String c : chunks) {
            short[] a;
            synchronized (synth) {
                a = synth.synth(c);
            }
            if (a == null || a.length == 0) return false;
            parts.add(a);
            if (sink != null && !sink.chunk(a, rate)) return false;
        }
        if (cache != null) {
            short[] all;
            if (parts.size() == 1) {
                all = parts.get(0);
            } else {
                // בין מקטעים: הפסקה קצרה, כמו פסיק
                List<short[]> withGaps = new ArrayList<>();
                List<Boolean> speech = new ArrayList<>();
                for (int i = 0; i < parts.size(); i++) {
                    if (i > 0) {
                        withGaps.add(Pcm.silence(rate, GAP_MS));
                        speech.add(false);
                    }
                    withGaps.add(parts.get(i));
                    speech.add(true);
                }
                all = Pcm.join(withGaps, speech, rate, 0);
            }
            cache.put(synth.voiceId(), sentence, all, rate);
        }
        return true;
    }

    /** ההפסקה בין מקטעים מסונתזים (גם בזרימה וגם במטמון, כדי שיישמע אותו דבר). */
    public static final int GAP_MS = 120;
}
