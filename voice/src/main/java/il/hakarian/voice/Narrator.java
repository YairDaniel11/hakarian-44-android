package il.hakarian.voice;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * הקריין: מקבל טקסט, ומשמיע כל משפט מהמקור המהיר ביותר שיש לו -
 * בנק המשפטים, אחר כך המטמון, אחר כך המנוע שלנו (בזרימה: המקטע הבא מסונתז בזמן שהנוכחי מושמע),
 * ובסוף מנוע הגיבוי (TextToSpeech של המערכת).
 *
 * <p>שני תהליכונים לכל הקראה: מפיק (מכין שמע) ומשמיע. speak() חדש או stop() עוצרים מיד.
 * המאזין נקרא מתהליכון ההשמעה, לא מהתהליכון הראשי.
 */
public final class Narrator {
    public interface Listener {
        /** completed=false אם ההקראה נעצרה או הוחלפה בהקראה אחרת. */
        void onDone(boolean completed);
    }

    /** מאיפה הגיע השמע של כל משפט - לבדיקות ולמדידה במכשיר. */
    public enum Source { BANK, CACHE, SYNTH, FALLBACK }

    public interface Trace {
        void sentence(String sentence, Source source, long msToFirstAudio);
    }

    private static final Object END = new Object();

    private static final class Pcm16 {
        final short[] pcm;
        final int rate;
        Pcm16(short[] pcm, int rate) { this.pcm = pcm; this.rate = rate; }
    }

    private static final class Text {
        final String sentence;
        Text(String s) { sentence = s; }
    }

    private final VoiceStack voice;
    private final AudioSink sink;
    private final Fallback fallback;
    private volatile Trace trace;

    private final Object lock = new Object();
    private int generation;
    private Thread producer, player;
    private Listener listener;

    public Narrator(VoiceStack voice, AudioSink sink, Fallback fallback) {
        this.voice = voice;
        this.sink = sink;
        this.fallback = fallback;
    }

    public void setTrace(Trace t) { trace = t; }

    /** מתחיל להקריא (ועוצר הקראה קודמת). */
    public void speak(String text, Listener l) {
        synchronized (lock) {
            stopLocked();
            final int gen = ++generation;
            final List<String> sentences = Sentences.split(text, 0);
            final BlockingQueue<Object> q = new LinkedBlockingQueue<>();
            listener = l;
            producer = new Thread(new Runnable() {
                @Override public void run() { produce(gen, sentences, q); }
            }, "narrator-produce");
            player = new Thread(new Runnable() {
                @Override public void run() { play(gen, q); }
            }, "narrator-play");
            producer.setPriority(Thread.NORM_PRIORITY - 1);
            player.setPriority(Thread.MAX_PRIORITY);
            producer.start();
            player.start();
        }
    }

    public void stop() {
        synchronized (lock) {
            stopLocked();
        }
    }

    public boolean isSpeaking() {
        synchronized (lock) {
            return player != null && player.isAlive();
        }
    }

    public void release() {
        stop();
        sink.release();
    }

    private void stopLocked() {
        generation++;
        Listener l = listener;
        listener = null;
        Thread pl = player, pr = producer;
        player = null;
        producer = null;
        if (pr != null) pr.interrupt();
        if (pl != null) {
            sink.stop();
            if (fallback != null) fallback.stop();
            pl.interrupt();
            try {
                // ההשמעה הישנה חייבת להסתיים לפני שהחדשה כותבת לאותו AudioTrack
                pl.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            // ההשמעה הישנה כבר לא תקרא למאזין (generation השתנה), אז מודיעים כאן
            if (l != null) l.onDone(false);
        }
        // את המפיק לא מחכים לו: הוא אולי באמצע סינתזה איטית. הוא בודק generation ולא כותב לתור החדש.
    }

    private boolean alive(int gen) {
        synchronized (lock) {
            return gen == generation;
        }
    }

    private void produce(final int gen, List<String> sentences, final BlockingQueue<Object> q) {
        try {
            for (String s : sentences) {
                if (!alive(gen)) return;
                long t0 = System.currentTimeMillis();
                int[] rate = new int[1];
                short[] ready = voice.ready(s, rate);
                if (ready != null) {
                    q.put(new Pcm16(ready, rate[0]));
                    report(s, voice.bank != null && voice.bank.plan(HebrewSpeech.words(s)) != null
                            ? Source.BANK : Source.CACHE, System.currentTimeMillis() - t0);
                    continue;
                }
                final long start = t0;
                final String sentence = s;
                final boolean[] first = {true};
                boolean ok = voice.synthesize(s, new VoiceStack.ChunkSink() {
                    @Override public boolean chunk(short[] pcm, int sampleRate) {
                        if (!alive(gen)) return false;
                        if (first[0]) {
                            first[0] = false;
                            report(sentence, Source.SYNTH, System.currentTimeMillis() - start);
                        } else {
                            q.add(new Pcm16(Pcm.silence(sampleRate, VoiceStack.GAP_MS), sampleRate));
                        }
                        q.add(new Pcm16(pcm, sampleRate));
                        return true;
                    }
                });
                if (!alive(gen)) return;
                if (!ok) {
                    if (!first[0]) {
                        // המנוע נכשל באמצע משפט: לא מקריאים שוב את מה שכבר נשמע, ממשיכים הלאה
                        continue;
                    }
                    if (fallback != null) {
                        q.put(new Text(s));
                        report(s, Source.FALLBACK, System.currentTimeMillis() - t0);
                    }
                }
            }
        } catch (InterruptedException ignored) {
            // נעצר
        } finally {
            q.add(END);
        }
    }

    private void play(int gen, BlockingQueue<Object> q) {
        boolean completed = false;
        try {
            sink.begin();
            while (true) {
                Object item = q.take();
                if (!alive(gen)) break;
                if (item == END) {
                    completed = sink.drain() && alive(gen);
                    break;
                }
                if (item instanceof Pcm16) {
                    Pcm16 p = (Pcm16) item;
                    if (!sink.write(p.pcm, p.rate)) break;
                } else if (item instanceof Text) {
                    if (!sink.drain()) break;
                    fallback.speakBlocking(((Text) item).sentence);
                }
            }
        } catch (InterruptedException ignored) {
            // נעצר
        }
        Listener l = null;
        synchronized (lock) {
            if (gen == generation) {
                l = listener;
                listener = null;
                player = null;
                producer = null;
            }
        }
        if (l != null) l.onDone(completed);
    }

    private void report(String s, Source src, long ms) {
        Trace t = trace;
        if (t != null) t.sentence(s, src, ms);
    }
}
