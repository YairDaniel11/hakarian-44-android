package il.hakarian.voice;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * מטמון בדיסק של משפטים שכבר סונתזו (LRU לפי גודל כולל). כל משפט בקובץ משלו, דחוס ב-{@link Adpcm}.
 * שם הקובץ: SHA-1 של מזהה הקול + המפתח המדובר של המשפט, כך שניסוח שונה של אותו משפט
 * ("18:05" / "18:05.") פוגע באותו קובץ, וקול אחר לא מקבל שמע של קול ישן.
 *
 * <p>מומלץ בתיקייה פנימית (getFilesDir) - ב-sdcard של אנדרואיד 4.4 (FAT) setLastModified לא תמיד עובד,
 * ולכן סדר השימוש נשמר גם בזיכרון.
 */
public final class SpeechCache {
    private static final byte[] MAGIC = {'H', 'K', 'C', '1'};
    private static final String EXT = ".hkc";

    private final File dir;
    private final long maxBytes;
    /** שם קובץ -> [גודל, זמן שימוש אחרון]. */
    private final Map<String, long[]> files = new HashMap<>();
    private long total;
    private long clock;

    public SpeechCache(File dir, long maxBytes) {
        this.dir = dir;
        this.maxBytes = maxBytes;
        if (!dir.isDirectory() && !dir.mkdirs()) {
            // ממשיכים: get יחזיר null ו-put ייכשל בשקט
        }
        File[] list = dir.listFiles();
        if (list != null) {
            for (File f : list) {
                if (f.getName().endsWith(".tmp")) { //noinspection ResultOfMethodCallIgnored
                    f.delete();
                    continue;
                }
                if (!f.getName().endsWith(EXT)) continue;
                long t = f.lastModified();
                files.put(f.getName(), new long[]{f.length(), t});
                total += f.length();
                clock = Math.max(clock, t);
            }
        }
    }

    /** שם הקובץ למשפט. */
    public static String fileName(String voiceId, String sentence) {
        String key = voiceId + "\u0001" + HebrewSpeech.key(sentence);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] h = md.digest(key.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b & 0xff));
            return sb.append(EXT).toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public synchronized boolean has(String voiceId, String sentence) {
        return files.containsKey(fileName(voiceId, sentence));
    }

    /** השמע השמור, או null. sampleRateOut[0] מקבל את קצב הדגימה. */
    public synchronized short[] get(String voiceId, String sentence, int[] sampleRateOut) {
        String name = fileName(voiceId, sentence);
        long[] meta = files.get(name);
        if (meta == null) return null;
        File f = new File(dir, name);
        try {
            byte[] all = readAll(f);
            if (all.length < 12 || all[0] != MAGIC[0] || all[1] != MAGIC[1] || all[2] != MAGIC[2] || all[3] != MAGIC[3]) {
                throw new IOException("bad cache file");
            }
            int rate = le32(all, 4), n = le32(all, 8);
            if (all.length < 12 + Adpcm.encodedSize(n)) throw new IOException("truncated cache file");
            if (sampleRateOut != null) sampleRateOut[0] = rate;
            meta[1] = touch(f);
            return Adpcm.decode(all, 12, n);
        } catch (IOException e) {
            remove(name);
            return null;
        }
    }

    /** שומר (כותב לקובץ זמני ומשנה שם, כדי שקריסה באמצע לא תשאיר קובץ שבור). */
    public synchronized boolean put(String voiceId, String sentence, short[] pcm, int sampleRate) {
        if (pcm == null || pcm.length == 0) return false;
        String name = fileName(voiceId, sentence);
        byte[] enc = Adpcm.encode(pcm);
        File tmp = new File(dir, name + ".tmp"), dst = new File(dir, name);
        try {
            OutputStream out = new FileOutputStream(tmp);
            try {
                out.write(MAGIC);
                byte[] h = new byte[8];
                put32(h, 0, sampleRate);
                put32(h, 4, pcm.length);
                out.write(h);
                out.write(enc);
            } finally {
                out.close();
            }
            if (dst.exists()) remove(name);
            if (!tmp.renameTo(dst)) throw new IOException("rename failed");
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        long size = dst.length();
        files.put(name, new long[]{size, touch(dst)});
        total += size;
        evict();
        return true;
    }

    public synchronized long totalBytes() { return total; }

    public synchronized int count() { return files.size(); }

    public synchronized void clear() {
        for (String name : new ArrayList<>(files.keySet())) remove(name);
    }

    private void evict() {
        if (total <= maxBytes) return;
        List<Map.Entry<String, long[]>> list = new ArrayList<>(files.entrySet());
        Collections.sort(list, new Comparator<Map.Entry<String, long[]>>() {
            @Override public int compare(Map.Entry<String, long[]> a, Map.Entry<String, long[]> b) {
                return a.getValue()[1] < b.getValue()[1] ? -1 : a.getValue()[1] == b.getValue()[1] ? 0 : 1;
            }
        });
        for (Map.Entry<String, long[]> e : list) {
            if (total <= maxBytes) break;
            remove(e.getKey());
        }
    }

    private void remove(String name) {
        long[] meta = files.remove(name);
        if (meta != null) total -= meta[0];
        //noinspection ResultOfMethodCallIgnored
        new File(dir, name).delete();
    }

    /** זמן שימוש מונוטוני: גם אם השעון של המערכת זז אחורה או setLastModified לא עובד. */
    private long touch(File f) {
        long now = Math.max(System.currentTimeMillis(), clock + 1);
        clock = now;
        //noinspection ResultOfMethodCallIgnored
        f.setLastModified(now);
        return now;
    }

    private static byte[] readAll(File f) throws IOException {
        long len = f.length();
        if (len > 64L * 1024 * 1024) throw new IOException("too big");
        byte[] b = new byte[(int) len];
        InputStream in = new FileInputStream(f);
        try {
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r < 0) throw new IOException("short read");
                off += r;
            }
        } finally {
            in.close();
        }
        return b;
    }

    private static int le32(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    private static void put32(byte[] b, int o, int v) {
        b[o] = (byte) v;
        b[o + 1] = (byte) (v >> 8);
        b[o + 2] = (byte) (v >> 16);
        b[o + 3] = (byte) (v >> 24);
    }
}
