package il.hakarian.voice;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** הקבצים ב-resources נוצרו ב-tools/phrasebank (Python). אם הבדיקה נכשלת - שני המימושים נפרדו. */
public class PythonParityTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    static byte[] resource(String name) throws Exception {
        InputStream in = PythonParityTest.class.getClassLoader().getResourceAsStream(name);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int r;
        while ((r = in.read(b)) > 0) out.write(b, 0, r);
        in.close();
        return out.toByteArray();
    }

    @Test public void encoderIsBitIdentical() throws Exception {
        short[] a = new short[777];
        for (int i = 0; i < a.length; i++) a[i] = (short) (i % 3 != 0 ? ((i * 7919) % 20001) - 10000 : (i * 13) % 3000);
        assertArrayEquals(resource("python_adpcm_777.bin"), Adpcm.encode(a));
    }

    @Test public void readsBankWrittenByPython() throws Exception {
        File f = tmp.newFile("bank.bin");
        FileOutputStream o = new FileOutputStream(f);
        o.write(resource("python_bank.bin"));
        o.close();
        PhraseBank b = PhraseBank.open(f);
        assertEquals("py-fixture", b.voiceId());
        assertEquals(16000, b.sampleRate());
        assertEquals(3, b.size());
        assertEquals(Arrays.asList("השעה", "שמונה עשרה", "וחמש דקות"), b.plan(HebrewSpeech.words("השעה 18:05")));
        byte[] ref = resource("python_bank_clip1.pcm");
        short[] clip = b.clip("שמונה עשרה");
        assertEquals(ref.length / 2, clip.length);
        for (int i = 0; i < clip.length; i++) {
            short s = (short) ((ref[2 * i] & 0xff) | (ref[2 * i + 1] << 8));
            assertEquals("sample " + i, s, clip[i]);
        }
        assertTrue(b.render(HebrewSpeech.words("השעה 18:05")).length > 0);
        b.close();
    }
}
