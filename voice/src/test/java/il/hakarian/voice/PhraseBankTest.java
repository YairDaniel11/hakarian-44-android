package il.hakarian.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.Arrays;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PhraseBankTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    static File smallBank(File f) throws Exception {
        new BankWriter(16000, "bank-v1")
                .add("השעה", Fakes.tone(4000))
                .add("שמונה עשרה", Fakes.tone(5000))
                .add("שמונה", Fakes.tone(3000))
                .add("עשרה", Fakes.tone(3000))
                .add("וחמש דקות", Fakes.tone(6000))
                .write(f);
        return f;
    }

    @Test public void headerAndLookup() throws Exception {
        PhraseBank b = PhraseBank.open(smallBank(tmp.newFile("bank.bin")));
        assertEquals(16000, b.sampleRate());
        assertEquals("bank-v1", b.voiceId());
        assertEquals(5, b.size());
        assertTrue(b.contains("וחמש דקות"));
        assertEquals(5000, b.clip("שמונה עשרה").length);
        b.close();
    }

    @Test public void longestMatchWins() throws Exception {
        PhraseBank b = PhraseBank.open(smallBank(tmp.newFile("bank.bin")));
        assertEquals(Arrays.asList("השעה", "שמונה עשרה", "וחמש דקות"), b.plan(HebrewSpeech.words("השעה 18:05")));
        b.close();
    }

    @Test public void notCoveredReturnsNull() throws Exception {
        PhraseBank b = PhraseBank.open(smallBank(tmp.newFile("bank.bin")));
        assertNull(b.plan(HebrewSpeech.words("השעה 19:05")));
        assertNull(b.render(HebrewSpeech.words("השעה 19:05")));
        b.close();
    }

    @Test public void renderJoinsWithCrossfadeAndPauses() throws Exception {
        PhraseBank b = PhraseBank.open(smallBank(tmp.newFile("bank.bin")));
        short[] a = b.render(HebrewSpeech.words("השעה, השעה 18:05"));
        assertNotNull(a);
        int fade = 16000 * PhraseBank.FADE_MS / 1000;
        int pause = 16000 * PhraseBank.PAUSE_MS / 1000;
        // השעה | הפסקה | השעה ~ שמונה עשרה ~ וחמש דקות  (שתי חפיפות)
        assertEquals(4000 + pause + 4000 + 5000 + 6000 - 2 * fade, a.length);
        b.close();
    }
}
