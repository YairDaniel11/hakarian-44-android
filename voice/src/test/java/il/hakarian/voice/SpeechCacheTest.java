package il.hakarian.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class SpeechCacheTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void putGetSameKeyForDifferentSpelling() throws Exception {
        SpeechCache c = new SpeechCache(tmp.newFolder("c"), 1 << 20);
        assertTrue(c.put("v", "השעה 18:05.", Fakes.tone(3000), 16000));
        int[] rate = new int[1];
        short[] a = c.get("v", "הַשָּׁעָה 18:05", rate);
        assertNotNull(a);
        assertEquals(3000, a.length);
        assertEquals(16000, rate[0]);
        assertNull("קול אחר - מטמון אחר", c.get("v2", "השעה 18:05", rate));
    }

    @Test public void survivesReopen() throws Exception {
        File dir = tmp.newFolder("c");
        new SpeechCache(dir, 1 << 20).put("v", "שלום", Fakes.tone(1000), 22050);
        SpeechCache c = new SpeechCache(dir, 1 << 20);
        assertEquals(1, c.count());
        assertTrue(c.has("v", "שלום"));
    }

    @Test public void evictsLeastRecentlyUsed() throws Exception {
        // כל קובץ כ-12+2000 בתים; מקום לשניים
        SpeechCache c = new SpeechCache(tmp.newFolder("c"), 4100);
        c.put("v", "אחד", Fakes.tone(4000), 16000);
        c.put("v", "שניים", Fakes.tone(4000), 16000);
        c.get("v", "אחד", null); // אחד עכשיו הכי חדש
        c.put("v", "שלוש", Fakes.tone(4000), 16000);
        assertTrue(c.has("v", "אחד"));
        assertFalse(c.has("v", "שניים"));
        assertTrue(c.has("v", "שלוש"));
        assertTrue(c.totalBytes() <= 4100);
    }

    @Test public void corruptFileIsDropped() throws Exception {
        File dir = tmp.newFolder("c");
        SpeechCache c = new SpeechCache(dir, 1 << 20);
        c.put("v", "שלום", Fakes.tone(1000), 16000);
        FileOutputStream out = new FileOutputStream(new File(dir, SpeechCache.fileName("v", "שלום")));
        out.write(new byte[]{1, 2, 3});
        out.close();
        SpeechCache c2 = new SpeechCache(dir, 1 << 20);
        assertNull(c2.get("v", "שלום", null));
        assertEquals(0, c2.count());
    }
}
