package il.hakarian.voice;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.BufferedReader;
import java.io.InputStreamReader;

import org.junit.Test;

/**
 * nakdimon_golden.tsv: מזהי כניסה ופלט argmax של nakdimon.onnx (הורץ ב-onnxruntime במחשב),
 * כדי לוודא שהקידוד וההרכבה ב-Java תואמים את מה שהמודל מצפה לו.
 */
public class NakdimonTextTest {
    static int[] ints(String csv) {
        String[] p = csv.split(",");
        int[] r = new int[p.length];
        for (int i = 0; i < p.length; i++) r[i] = Integer.parseInt(p[i]);
        return r;
    }

    @Test public void matchesGoldenVectors() throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(
                getClass().getClassLoader().getResourceAsStream("nakdimon_golden.tsv"), "UTF-8"));
        String line;
        int rows = 0;
        while ((line = r.readLine()) != null) {
            if (line.startsWith("#")) continue;
            String[] f = line.split("\t");
            float[] ids = NakdimonText.encode(f[0]);
            int[] expected = ints(f[1]);
            int[] got = new int[ids.length];
            for (int i = 0; i < ids.length; i++) got[i] = (int) ids[i];
            assertArrayEquals(f[0], expected, got);
            assertEquals(f[5], NakdimonText.decode(f[0], ints(f[2]), ints(f[3]), ints(f[4])));
            rows++;
        }
        r.close();
        assertEquals(4, rows);
    }

    @Test public void stripRemovesAllPoints() {
        assertEquals("השעה", NakdimonText.strip("הַשָּׁעָה"));
        assertEquals("כלבית", NakdimonText.strip("כָּל־בַּיִת"));
    }

    @Test public void argmax() {
        assertArrayEquals(new int[]{2, 0}, NakdimonText.argmax(new float[]{0f, 1f, 3f, 5f, -1f, 2f}, 2, 3));
    }

    @Test public void diacritizeWithModel() {
        NakdimonText.Model fake = new NakdimonText.Model() {
            @Override public int[][] run(float[] ids) {
                int n = ids.length;
                int[] niq = new int[n], dag = new int[n], sin = new int[n];
                for (int i = 0; i < n; i++) { niq[i] = 9; dag[i] = 1; sin[i] = 1; } // 9 = U+05B7 פתח
                return new int[][]{niq, dag, sin};
            }
        };
        assertEquals("ב\u05B7ב\u05B7", NakdimonText.diacritize(fake, "בְּב"));
        assertEquals("בב", NakdimonText.diacritize(null, "בְּב"));
    }
}
