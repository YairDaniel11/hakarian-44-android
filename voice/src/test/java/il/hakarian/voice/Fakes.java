package il.hakarian.voice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** מימושים מדומים לבדיקות. */
final class Fakes {
    private Fakes() {}

    /** "מסנתז" שמחזיר אורך לפי מספר התווים, ורושם מה ביקשו ממנו. */
    static final class FakeSynth implements Synth {
        final List<String> calls = Collections.synchronizedList(new ArrayList<String>());
        volatile long delayMs;
        volatile boolean fail;

        @Override public String voiceId() { return "fake-v1"; }

        @Override public int sampleRate() { return 16000; }

        @Override public short[] synth(String text) {
            calls.add(text);
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (fail) return null;
            short[] a = new short[text.length() * 100];
            for (int i = 0; i < a.length; i++) a[i] = (short) (1000 * Math.sin(i * 0.1));
            return a;
        }
    }

    /** יעד השמעה שרק אוסף. */
    static final class FakeSink implements AudioSink {
        final List<Integer> rates = Collections.synchronizedList(new ArrayList<Integer>());
        volatile int samples;
        volatile int drains;
        volatile boolean stopped;
        volatile long writeDelayMs;

        @Override public void begin() { stopped = false; }

        @Override public boolean write(short[] pcm, int sampleRate) throws InterruptedException {
            if (stopped) return false;
            if (writeDelayMs > 0) Thread.sleep(writeDelayMs);
            if (stopped) return false;
            rates.add(sampleRate);
            samples += pcm.length;
            return true;
        }

        @Override public boolean drain() {
            drains++;
            return !stopped;
        }

        @Override public void stop() { stopped = true; }

        @Override public void release() {}
    }

    static final class FakeFallback implements Fallback {
        final List<String> spoken = Collections.synchronizedList(new ArrayList<String>());

        @Override public void speakBlocking(String sentence) { spoken.add(sentence); }

        @Override public void stop() {}
    }

    static short[] tone(int n) {
        short[] a = new short[n];
        for (int i = 0; i < n; i++) a[i] = (short) (3000 * Math.sin(i * 0.05));
        return a;
    }
}
