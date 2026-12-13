package il.hakarian.voice;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * כותב קובץ בנק משפטים באותו פורמט ש-{@link PhraseBank} קורא.
 * הבנייה הרגילה נעשית ב-Python (tools/phrasebank/build_bank.py); המחלקה הזו משמשת לבדיקות
 * ולמי שרוצה לבנות בנק מקבצי WAV מתוך Java.
 */
public final class BankWriter {
    private final int sampleRate;
    private final String voiceId;
    private final Map<String, short[]> clips = new LinkedHashMap<>();

    public BankWriter(int sampleRate, String voiceId) {
        this.sampleRate = sampleRate;
        this.voiceId = voiceId;
    }

    public BankWriter add(String key, short[] pcm) {
        clips.put(key, pcm);
        return this;
    }

    public void write(File f) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        head.write(new byte[]{'H', 'K', 'B', '1'});
        le32(head, 1);
        le32(head, sampleRate);
        le32(head, clips.size());
        str(head, voiceId);
        // גודל הכותרת ידוע מראש: אפשר לחשב היסטים
        int indexSize = 0;
        for (String k : clips.keySet()) indexSize += 2 + k.getBytes("UTF-8").length + 8;
        long off = head.size() + indexSize;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (Map.Entry<String, short[]> e : clips.entrySet()) {
            str(head, e.getKey());
            le32(head, (int) off);
            le32(head, e.getValue().length);
            byte[] enc = Adpcm.encode(e.getValue());
            data.write(enc);
            off += enc.length;
        }
        OutputStream out = new FileOutputStream(f);
        try {
            head.writeTo(out);
            data.writeTo(out);
        } finally {
            out.close();
        }
    }

    private static void le32(OutputStream o, int v) throws IOException {
        o.write(v);
        o.write(v >> 8);
        o.write(v >> 16);
        o.write(v >> 24);
    }

    private static void str(OutputStream o, String s) throws IOException {
        byte[] b = s.getBytes("UTF-8");
        o.write(b.length);
        o.write(b.length >> 8);
        o.write(b);
    }
}
