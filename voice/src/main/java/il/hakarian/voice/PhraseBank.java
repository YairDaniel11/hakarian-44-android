package il.hakarian.voice;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * בנק משפטים: קטעי דיבור מוכנים מראש (נוצרו במחשב בקול טוב) שמחוברים בזמן ההשמעה.
 *
 * <p>פורמט הקובץ (little-endian), נכתב ע"י tools/phrasebank/build_bank.py:
 * <pre>
 * "HKB1" | int32 גרסה=1 | int32 קצב דגימה | int32 מספר קטעים | str מזהה קול
 * לכל קטע: str מפתח | int32 היסט בקובץ | int32 מספר דגימות
 * ואחר כך הנתונים: לכל קטע בלוק {@link Adpcm}.
 * str = uint16 אורך + UTF-8.
 * </pre>
 * המפתח הוא מילים מדוברות כמו ש-{@link HebrewSpeech#words} מחזיר, מופרדות ברווח.
 */
public final class PhraseBank implements Closeable {
    public static final int FADE_MS = 12;
    public static final int PAUSE_MS = 170;

    private static final class Entry {
        final long offset;
        final int samples;

        Entry(long offset, int samples) {
            this.offset = offset;
            this.samples = samples;
        }
    }

    private final RandomAccessFile file;
    private final Map<String, Entry> index;
    private final int sampleRate;
    private final String voiceId;
    private final int maxWords;
    /** קטעים מפוענחים אחרונים (מספרים ומילות חיבור חוזרים הרבה). */
    private final LinkedHashMap<String, short[]> recent = new LinkedHashMap<String, short[]>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, short[]> e) { return size() > 96; }
    };

    private PhraseBank(RandomAccessFile file, Map<String, Entry> index, int sampleRate, String voiceId) {
        this.file = file;
        this.index = index;
        this.sampleRate = sampleRate;
        this.voiceId = voiceId;
        int mw = 1;
        for (String k : index.keySet()) mw = Math.max(mw, k.split(" ").length);
        this.maxWords = mw;
    }

    public static PhraseBank open(File f) throws IOException {
        InputStream in = new BufferedInputStream(new FileInputStream(f), 1 << 16);
        try {
            DataInputStream d = new DataInputStream(in);
            byte[] magic = new byte[4];
            d.readFully(magic);
            if (magic[0] != 'H' || magic[1] != 'K' || magic[2] != 'B' || magic[3] != '1') {
                throw new IOException("זה לא קובץ בנק משפטים: " + f);
            }
            int version = le32(d);
            if (version != 1) throw new IOException("גרסת בנק לא נתמכת: " + version);
            int rate = le32(d);
            int count = le32(d);
            String voice = str(d);
            Map<String, Entry> idx = new HashMap<>(count * 2);
            for (int i = 0; i < count; i++) {
                String key = str(d);
                long off = le32(d) & 0xffffffffL;
                int n = le32(d);
                idx.put(key, new Entry(off, n));
            }
            return new PhraseBank(new RandomAccessFile(f, "r"), idx, rate, voice);
        } finally {
            in.close();
        }
    }

    public int sampleRate() { return sampleRate; }

    public String voiceId() { return voiceId; }

    public int size() { return index.size(); }

    public boolean contains(String key) { return index.containsKey(key); }

    /**
     * מתכנן כיסוי של האסימונים בקטעים מהבנק (התאמה חמדנית של הצירוף הארוך ביותר).
     * מחזיר את רשימת המפתחות (והפסקות), או null אם יש מילה שאין לה קטע.
     */
    public List<String> plan(List<String> tokens) {
        List<String> keys = new ArrayList<>();
        int i = 0;
        while (i < tokens.size()) {
            if (HebrewSpeech.PAUSE.equals(tokens.get(i))) {
                keys.add(HebrewSpeech.PAUSE);
                i++;
                continue;
            }
            String found = null;
            int used = 0;
            for (int n = Math.min(maxWords, tokens.size() - i); n >= 1 && found == null; n--) {
                StringBuilder sb = new StringBuilder();
                boolean ok = true;
                for (int j = i; j < i + n; j++) {
                    String t = tokens.get(j);
                    if (HebrewSpeech.PAUSE.equals(t)) { ok = false; break; }
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(t);
                }
                if (ok && index.containsKey(sb.toString())) {
                    found = sb.toString();
                    used = n;
                }
            }
            if (found == null) return null;
            keys.add(found);
            i += used;
        }
        return keys.isEmpty() ? null : keys;
    }

    /** משמיע את האסימונים מהבנק, או null אם הם לא מכוסים במלואם. */
    public short[] render(List<String> tokens) throws IOException {
        List<String> keys = plan(tokens);
        if (keys == null) return null;
        List<short[]> parts = new ArrayList<>();
        List<Boolean> speech = new ArrayList<>();
        for (String k : keys) {
            if (HebrewSpeech.PAUSE.equals(k)) {
                parts.add(Pcm.silence(sampleRate, PAUSE_MS));
                speech.add(false);
            } else {
                parts.add(clip(k));
                speech.add(true);
            }
        }
        return Pcm.join(parts, speech, sampleRate, FADE_MS);
    }

    /** הקטע של מפתח אחד. */
    public synchronized short[] clip(String key) throws IOException {
        short[] c = recent.get(key);
        if (c != null) return c;
        Entry e = index.get(key);
        if (e == null) throw new IOException("אין בבנק: " + key);
        byte[] buf = new byte[Adpcm.encodedSize(e.samples)];
        file.seek(e.offset);
        file.readFully(buf);
        c = Adpcm.decode(buf, 0, e.samples);
        recent.put(key, c);
        return c;
    }

    @Override public synchronized void close() throws IOException {
        file.close();
    }

    private static int le32(DataInputStream d) throws IOException {
        int a = d.read(), b = d.read(), c = d.read(), e = d.read();
        if ((a | b | c | e) < 0) throw new EOFException();
        return a | (b << 8) | (c << 16) | (e << 24);
    }

    private static String str(DataInputStream d) throws IOException {
        int a = d.read(), b = d.read();
        if ((a | b) < 0) throw new EOFException();
        byte[] s = new byte[a | (b << 8)];
        d.readFully(s);
        return new String(s, "UTF-8");
    }
}
