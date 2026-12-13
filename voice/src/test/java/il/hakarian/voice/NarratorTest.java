package il.hakarian.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class NarratorTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final class Done implements Narrator.Listener {
        final CountDownLatch latch = new CountDownLatch(1);
        volatile Boolean completed;

        @Override public void onDone(boolean c) {
            completed = c;
            latch.countDown();
        }

        boolean await() throws InterruptedException { return latch.await(5, TimeUnit.SECONDS); }
    }

    @Test public void usesBankThenCacheThenSynthThenFallback() throws Exception {
        PhraseBank bank = PhraseBank.open(PhraseBankTest.smallBank(tmp.newFile("bank.bin")));
        SpeechCache cache = new SpeechCache(tmp.newFolder("cache"), 1 << 20);
        Fakes.FakeSynth synth = new Fakes.FakeSynth();
        cache.put(synth.voiceId(), "בוקר טוב", Fakes.tone(2000), 16000);
        Fakes.FakeSink sink = new Fakes.FakeSink();
        Fakes.FakeFallback fb = new Fakes.FakeFallback();
        Narrator n = new Narrator(new VoiceStack(bank, cache, synth), sink, fb);
        final List<Narrator.Source> sources = Collections.synchronizedList(new ArrayList<Narrator.Source>());
        n.setTrace(new Narrator.Trace() {
            @Override public void sentence(String s, Narrator.Source src, long ms) { sources.add(src); }
        });

        Done d = new Done();
        n.speak("השעה 18:05. בוקר טוב. מה נשמע?", d);
        assertTrue(d.await());
        assertTrue(d.completed);
        assertEquals(3, sources.size());
        assertEquals(Narrator.Source.BANK, sources.get(0));
        assertEquals(Narrator.Source.CACHE, sources.get(1));
        assertEquals(Narrator.Source.SYNTH, sources.get(2));
        assertEquals(Collections.singletonList("מה נשמע"), synth.calls);
        assertTrue("המשפט המסונתז נשמר במטמון", cache.has(synth.voiceId(), "מה נשמע?"));
        assertTrue(fb.spoken.isEmpty());

        synth.fail = true;
        Done d2 = new Done();
        n.speak("משפט חדש לגמרי", d2);
        assertTrue(d2.await());
        assertEquals(Collections.singletonList("משפט חדש לגמרי"), fb.spoken);
    }

    @Test public void streamsLongSentenceInChunks() throws Exception {
        Fakes.FakeSynth synth = new Fakes.FakeSynth();
        SpeechCache cache = new SpeechCache(tmp.newFolder("cache"), 1 << 20);
        Fakes.FakeSink sink = new Fakes.FakeSink();
        Narrator n = new Narrator(new VoiceStack(null, cache, synth), sink, null);
        String s = "זה משפט ארוך מאוד שנכתב כדי לבדוק זרימה, ויש בו כמה חלקים שמופרדים בפסיקים, "
                + "ועוד חלק נוסף שמאריך אותו עוד יותר, וגם חלק אחרון שסוגר את הכול";
        Done d = new Done();
        n.speak(s, d);
        assertTrue(d.await());
        assertTrue(synth.calls.size() >= 2);
        assertTrue(synth.calls.get(0).length() <= VoiceStack.FIRST_CHUNK);
        int[] rate = new int[1];
        short[] cached = cache.get(synth.voiceId(), s, rate);
        assertEquals("מה שנשמע = מה שנשמר", sink.samples, cached.length);
    }

    @Test public void stopReportsNotCompletedAndNextSpeakWorks() throws Exception {
        Fakes.FakeSynth synth = new Fakes.FakeSynth();
        synth.delayMs = 200;
        Fakes.FakeSink sink = new Fakes.FakeSink();
        sink.writeDelayMs = 100;
        Narrator n = new Narrator(new VoiceStack(null, null, synth), sink, null);
        Done d = new Done();
        n.speak("אחד. שניים. שלוש. ארבע. חמש.", d);
        Thread.sleep(300);
        n.stop();
        assertTrue(d.await());
        assertFalse(d.completed);

        synth.delayMs = 0;
        sink.writeDelayMs = 0;
        Done d2 = new Done();
        n.speak("שוב", d2);
        assertTrue(d2.await());
        assertTrue(d2.completed);
    }

    @Test public void newSpeakReplacesOld() throws Exception {
        Fakes.FakeSynth synth = new Fakes.FakeSynth();
        synth.delayMs = 100;
        Fakes.FakeSink sink = new Fakes.FakeSink();
        Narrator n = new Narrator(new VoiceStack(null, null, synth), sink, null);
        Done first = new Done(), second = new Done();
        n.speak("ראשון. ועוד. ועוד. ועוד.", first);
        Thread.sleep(150);
        n.speak("שני", second);
        assertTrue(first.await());
        assertFalse(first.completed);
        assertTrue(second.await());
        assertTrue(second.completed);
    }
}
