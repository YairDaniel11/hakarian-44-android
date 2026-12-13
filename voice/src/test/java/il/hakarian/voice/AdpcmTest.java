package il.hakarian.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AdpcmTest {
    static short[] sine(int n, int rate, double hz, double amp) {
        short[] a = new short[n];
        for (int i = 0; i < n; i++) a[i] = (short) Math.round(amp * Math.sin(2 * Math.PI * hz * i / rate));
        return a;
    }

    @Test public void sizes() {
        assertEquals(4, Adpcm.encodedSize(0));
        assertEquals(5, Adpcm.encodedSize(1));
        assertEquals(5, Adpcm.encodedSize(2));
        assertEquals(6, Adpcm.encodedSize(3));
        assertEquals(Adpcm.encodedSize(1001), Adpcm.encode(new short[1001]).length);
    }

    @Test public void roundTripSnr() {
        short[] a = sine(16000, 16000, 440, 12000);
        short[] b = Adpcm.decode(Adpcm.encode(a), 0, a.length);
        assertEquals(a.length, b.length);
        double sig = 0, err = 0;
        for (int i = 0; i < a.length; i++) {
            sig += (double) a[i] * a[i];
            double d = a[i] - b[i];
            err += d * d;
        }
        double snr = 10 * Math.log10(sig / err);
        assertTrue("snr=" + snr, snr > 20);
    }

    @Test public void offsetDecode() {
        short[] a = sine(777, 22050, 300, 8000);
        byte[] enc = Adpcm.encode(a);
        byte[] shifted = new byte[enc.length + 10];
        System.arraycopy(enc, 0, shifted, 10, enc.length);
        short[] b = Adpcm.decode(shifted, 10, a.length);
        short[] c = Adpcm.decode(enc, 0, a.length);
        for (int i = 0; i < a.length; i++) assertEquals(c[i], b[i]);
    }

    @Test public void silenceStaysQuiet() {
        short[] b = Adpcm.decode(Adpcm.encode(new short[500]), 0, 500);
        for (short s : b) assertTrue(Math.abs(s) < 16);
    }
}
