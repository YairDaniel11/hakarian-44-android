package il.hakarian.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PrecacheTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void skipsBankAndCachedAndDuplicates() throws Exception {
        PhraseBank bank = PhraseBank.open(PhraseBankTest.smallBank(tmp.newFile("bank.bin")));
        SpeechCache cache = new SpeechCache(tmp.newFolder("cache"), 1 << 20);
        Fakes.FakeSynth synth = new Fakes.FakeSynth();
        cache.put(synth.voiceId(), "בוקר טוב", Fakes.tone(100), 16000);
        VoiceStack v = new VoiceStack(bank, cache, synth);
        Precache.Result r = Precache.run(Arrays.asList(
                "השעה 18:05. בוקר טוב.", "שקיעת החמה היום ב18:32", "שקיעת החמה היום ב-18:32."), v, null);
        assertEquals(1, r.synthesized);
        assertEquals(2, r.alreadyReady);
        assertTrue(cache.has(synth.voiceId(), "שקיעת החמה היום ב18:32"));
    }

    @Test public void stopsWhenConditionFails() throws Exception {
        SpeechCache cache = new SpeechCache(tmp.newFolder("cache"), 1 << 20);
        Fakes.FakeSynth synth = new Fakes.FakeSynth();
        final int[] budget = {2};
        Precache.Result r = Precache.run(Arrays.asList("א. ב. ג. ד."), new VoiceStack(null, cache, synth),
                new Precache.Condition() {
                    @Override public boolean keepGoing() { return budget[0]-- > 0; }
                });
        assertTrue(r.stoppedEarly);
        assertEquals(2, r.synthesized);
    }
}
