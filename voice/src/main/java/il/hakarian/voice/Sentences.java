package il.hakarian.voice;

import java.util.ArrayList;
import java.util.List;

/**
 * חלוקת טקסט למשפטים ולמקטעים לזרימה (סינתזה של המקטע הבא בזמן שהנוכחי מושמע).
 *
 * <p>split() מתנהג כמו Speaker.sentences באפליקציה הראשית: שובר אחרי . ? ! : ; ושורה חדשה,
 * ובמשפט ארוך מ-maxLen גם אחרי פסיק. נקודה או נקודתיים בין ספרות (18:05, 3.5) לא שוברות.
 */
public final class Sentences {
    private Sentences() {}

    public static final int SPEAKER_MAX = 180;

    public static List<String> split(String text) {
        return split(text, SPEAKER_MAX);
    }

    public static List<String> split(String text, int maxLen) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        StringBuilder cur = new StringBuilder();
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                flush(cur, out);
                continue;
            }
            cur.append(c);
            if (c == '.' || c == ':' ) {
                boolean digitBefore = i > 0 && Character.isDigit(text.charAt(i - 1));
                boolean digitAfter = i + 1 < n && Character.isDigit(text.charAt(i + 1));
                if (digitBefore && digitAfter) continue;
                flush(cur, out);
            } else if (c == '?' || c == '!' || c == ';') {
                flush(cur, out);
            }
        }
        flush(cur, out);
        if (maxLen <= 0) return out;
        List<String> res = new ArrayList<>();
        for (String s : out) {
            if (s.length() <= maxLen) res.add(s);
            else res.addAll(splitAt(s, ',', maxLen));
        }
        return res;
    }

    /**
     * מקטעים לזרימה: המקטע הראשון קצר (כדי שהשמע יתחיל מהר), השאר עד maxLen תווים, לפי משפטים ופסיקים.
     */
    public static List<String> chunks(String text, int firstMax, int maxLen) {
        List<String> res = new ArrayList<>();
        for (String s : split(text, 0)) {
            int limit = res.isEmpty() ? firstMax : maxLen;
            if (s.length() <= limit) {
                res.add(s);
                continue;
            }
            List<String> parts = splitAt(s, ',', limit);
            // אחרי המקטע הראשון מאחדים חזרה עד maxLen
            if (res.isEmpty() && parts.size() > 1) {
                res.add(parts.get(0));
                parts = regroup(parts.subList(1, parts.size()), maxLen);
            }
            res.addAll(parts);
        }
        return res;
    }

    private static List<String> regroup(List<String> parts, int maxLen) {
        List<String> res = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String p : parts) {
            if (cur.length() > 0 && cur.length() + 1 + p.length() > maxLen) {
                res.add(cur.toString());
                cur.setLength(0);
            }
            if (cur.length() > 0) cur.append(' ');
            cur.append(p);
        }
        if (cur.length() > 0) res.add(cur.toString());
        return res;
    }

    /** חלוקה אחרי sep כך שכל חלק עד maxLen אם אפשר; חלק בלי sep נשבר ברווח. */
    private static List<String> splitAt(String s, char sep, int maxLen) {
        List<String> pieces = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            cur.append(c);
            if (c == sep) {
                pieces.add(cur.toString().trim());
                cur.setLength(0);
            }
        }
        if (cur.toString().trim().length() > 0) pieces.add(cur.toString().trim());
        List<String> res = new ArrayList<>();
        StringBuilder acc = new StringBuilder();
        for (String p : pieces) {
            if (p.isEmpty()) continue;
            if (acc.length() > 0 && acc.length() + 1 + p.length() > maxLen) {
                res.add(acc.toString());
                acc.setLength(0);
            }
            if (acc.length() > 0) acc.append(' ');
            acc.append(p);
            while (acc.length() > maxLen) {
                int cut = acc.lastIndexOf(" ", maxLen);
                if (cut <= 0) break;
                res.add(acc.substring(0, cut));
                acc.delete(0, cut + 1);
            }
        }
        if (acc.length() > 0) res.add(acc.toString());
        return res;
    }

    private static void flush(StringBuilder cur, List<String> out) {
        String s = cur.toString().trim();
        if (!s.isEmpty() && hasContent(s)) out.add(s);
        cur.setLength(0);
    }

    private static boolean hasContent(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetterOrDigit(s.charAt(i))) return true;
        return false;
    }
}
