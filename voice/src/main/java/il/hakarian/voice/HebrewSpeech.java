package il.hakarian.voice;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * הופך משפט כתוב לרצף מילים מדוברות: שעות, מספרים ותאריכים במילים, בלי ניקוד ובלי פיסוק.
 * הפסקה (פסיק, נקודתיים) מסומנת באסימון {@link #PAUSE}.
 * התוצאה משמשת גם כמפתח לבנק המשפטים וגם כמפתח למטמון - לכן חייבת להיות דטרמיניסטית.
 */
public final class HebrewSpeech {
    private HebrewSpeech() {}

    /** אסימון הפסקה קצרה בתוך משפט. */
    public static final String PAUSE = ",";

    private static final Pattern NIQQUD = Pattern.compile("[\u0591-\u05BD\u05BF-\u05C7]");
    private static final Pattern TIME = Pattern.compile("^([והבלמש]{0,3})-?(\\d{1,2}):(\\d{2})$");
    private static final Pattern NUMBER = Pattern.compile("^([והבלמש]{0,3})-?(\\d{1,6})$");
    private static final Pattern DECIMAL = Pattern.compile("^([והבלמש]{0,3})-?(\\d{1,6})\\.(\\d{1,3})$");
    private static final Pattern DATE = Pattern.compile("^([והבלמש]{0,3})-?(\\d{1,2})[./](\\d{1,2})(?:[./](\\d{2,4}))?$");

    static final String[] GREG_MONTHS = {"ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט",
            "ספטמבר", "אוקטובר", "נובמבר", "דצמבר"};

    /** שמות עצם בזכר שמשפיעים על צורת המספר שלפניהם (שלושה ימים). כל השאר - נקבה (שלוש דקות). */
    private static final Set<String> MASC_NOUNS = new HashSet<>();
    /** שמות עצם בנקבה (לזיהוי שזה באמת שם עצם ולכן צריך סמיכות ב-2). */
    private static final Set<String> FEM_NOUNS = new HashSet<>();

    static {
        String[] m = {"ימים", "שבועות", "חודשים", "אנשים", "ילדים", "שקלים", "שקל", "אחוז", "אחוזים", "קילומטר",
                "קילומטרים", "מטר", "מטרים", "סנטימטר", "קילו", "גרם", "ליטר", "ליטרים", "דולר", "פרקים", "דפים",
                "מזמורים", "פריטים", "פתקים", "שעונים", "קבצים", "מספרים", "אנשי", "לילות"};
        for (String s : m) MASC_NOUNS.add(s);
        String[] f = {"דקות", "שעות", "שניות", "שנים", "פעמים", "מעלות", "הודעות", "שיחות", "תזכורות", "שורות",
                "מילים", "אותיות", "קומות", "נקודות", "דקה", "שעה", "שנייה", "שנה", "פעם"};
        for (String s : f) FEM_NOUNS.add(s);
    }

    /** מסיר ניקוד וטעמים (משאיר מקף עברי כרווח). */
    public static String stripNiqqud(String s) {
        return NIQQUD.matcher(s.replace('\u05BE', ' ')).replaceAll("");
    }

    /** מחבר את האסימונים למחרוזת אחת (מפתח למטמון). */
    public static String join(List<String> tokens) {
        StringBuilder sb = new StringBuilder();
        for (String t : tokens) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
        }
        return sb.toString();
    }

    /** המשפט כרשימת מילים מדוברות והפסקות. */
    public static List<String> words(String sentence) {
        String s = stripNiqqud(sentence)
                .replace('\u05F4', '"').replace('\u05F3', '\'')
                .replace('“', '"').replace('”', '"').replace('’', '\'')
                .replace('–', ' ').replace('—', ' ');
        String[] raw = s.trim().split("\\s+");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < raw.length; i++) {
            String tok = raw[i];
            if (tok.length() == 0) continue;
            // סוגריים ומרכאות מסביב
            tok = tok.replaceAll("^[(\\[{]+", "").replaceAll("[)\\]}]+$", "");
            boolean pauseAfter = false;
            Matcher end = Pattern.compile("[,;:.?!…]+$").matcher(tok);
            if (end.find()) {
                pauseAfter = true;
                tok = tok.substring(0, end.start());
            }
            tok = stripQuotesAround(tok);
            if (tok.length() > 0) {
                String next = i + 1 < raw.length ? stripQuotesAround(raw[i + 1].replaceAll("[,;:.?!…)\\]}]+$", "")) : "";
                expand(tok, next, out);
            }
            if (pauseAfter && !out.isEmpty() && !PAUSE.equals(out.get(out.size() - 1))) out.add(PAUSE);
        }
        while (!out.isEmpty() && PAUSE.equals(out.get(out.size() - 1))) out.remove(out.size() - 1);
        while (!out.isEmpty() && PAUSE.equals(out.get(0))) out.remove(0);
        return out;
    }

    /** מרכאות בתחילת/סוף מילה - אבל לא גרשיים של קיצור (כ"ג, ט'). */
    private static String stripQuotesAround(String t) {
        t = t.replaceAll("^[\"']+", "");
        // גרש בסוף מילה של אות אחת (ט', א') - חלק מהמילה
        if (t.matches(".*[א-ת]'$") && t.length() <= 3) return t;
        return t.replaceAll("\"+$", "");
    }

    private static void expand(String tok, String next, List<String> out) {
        Matcher m = TIME.matcher(tok);
        if (m.matches()) {
            int h = Integer.parseInt(m.group(2)), min = Integer.parseInt(m.group(3));
            if (h < 24 && min < 60) {
                addWords(m.group(1), HebrewNumbers.clock(h, min), out);
                return;
            }
        }
        m = DATE.matcher(tok);
        if (m.matches() && !NUMBER.matcher(tok).matches()) {
            int d = Integer.parseInt(m.group(2)), mo = Integer.parseInt(m.group(3));
            boolean decimalLooking = tok.indexOf('/') < 0 && m.group(4) == null && !isMonthContext(next);
            if (d >= 1 && d <= 31 && mo >= 1 && mo <= 12 && !decimalLooking) {
                String text = HebrewNumbers.masc(d) + " ב" + GREG_MONTHS[mo - 1];
                if (m.group(4) != null) {
                    int y = Integer.parseInt(m.group(4));
                    if (y < 100) y += 2000;
                    text += " " + HebrewNumbers.fem(y);
                }
                addWords(m.group(1), text, out);
                return;
            }
        }
        m = DECIMAL.matcher(tok);
        if (m.matches()) {
            addWords(m.group(1), HebrewNumbers.fem(Integer.parseInt(m.group(2))) + " נקודה "
                    + digitsAsWords(m.group(3)), out);
            return;
        }
        m = NUMBER.matcher(tok);
        if (m.matches()) {
            int n = Integer.parseInt(m.group(2));
            String nextCore = next.replaceAll("^ו-?", "");
            String text;
            if (MASC_NOUNS.contains(nextCore)) text = HebrewNumbers.beforeNoun(n, true);
            else if (FEM_NOUNS.contains(nextCore)) text = HebrewNumbers.beforeNoun(n, false);
            else if (isMonthContext(next) && n <= 31) text = HebrewNumbers.masc(n); // 13 בדצמבר
            else text = HebrewNumbers.fem(n);
            addWords(m.group(1), text, out);
            return;
        }
        // מילים עם מקף (ויקהל-פקודי) - בלי לפרק קידומת מספר (ו-10 טופל למעלה)
        if (tok.indexOf('-') > 0 && !tok.endsWith("-")) {
            for (String p : tok.split("-+")) if (p.length() > 0) out.add(p);
            return;
        }
        out.add(tok.replaceAll("-+$", ""));
    }

    private static boolean isMonthContext(String next) {
        String n = next.replaceAll("^[בל]-?", "");
        for (String g : GREG_MONTHS) if (g.equals(n)) return true;
        return n.equals("מרס");
    }

    private static String digitsAsWords(String d) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length(); i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(HebrewNumbers.FEM[d.charAt(i) - '0']);
        }
        return sb.toString();
    }

    /** מוסיף את המילים, והקידומת (ב, ו, ל...) נצמדת למילה הראשונה. */
    private static void addWords(String prefix, String text, List<String> out) {
        String[] w = text.split(" ");
        for (int i = 0; i < w.length; i++) out.add(i == 0 ? prefix + w[i] : w[i]);
    }

    /**
     * הטקסט כפי שיש להקריא אותו (מספרים, שעות ותאריכים במילים), לשליחה למנוע סינתזה.
     * הפסקה נצמדת למילה שלפניה כפסיק.
     */
    public static String spoken(String sentence) {
        StringBuilder sb = new StringBuilder();
        List<String> ws = words(sentence);
        for (int i = 0; i < ws.size(); i++) {
            String t = ws.get(i);
            if (i + 1 < ws.size() && HEB_MONTH_AFTER.matcher(ws.get(i + 1)).matches()) {
                String g = gematriaDay(t);
                if (g != null) t = g;
            }
            if (i > 0 && ws.get(i - 1).matches("^[בלו]?אדר$")) {
                if (t.equals("א'")) t = "אלף";
                else if (t.equals("ב'")) t = "בית";
            }
            if (PAUSE.equals(t)) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ',') sb.append(',');
                continue;
            }
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
        }
        int e = sb.length();
        while (e > 0 && sb.charAt(e - 1) == ',') e--;
        return sb.substring(0, e);
    }

    /** חודש עברי עם ב' (בכסלו, באדר...). */
    private static final Pattern HEB_MONTH_AFTER = Pattern.compile(
            "^ב(תשרי|חשון|חשוון|מרחשון|מרחשוון|כסלו|כסליו|טבת|שבט|אדר|ניסן|אייר|סיון|סיוון|תמוז|אב|אלול)$");
    private static final Pattern DAY_GEMATRIA = Pattern.compile("^([א-ט]|[יכ]|ל)['\"]?$|^(י|כ)\"[א-ט]$|^ט\"[וז]$|^ל\"$");
    private static final String[] LETTER_NAMES = {"אלף", "בית", "גימל", "דלת", "הא", "וו", "זין", "חית", "טית", "יוד",
            "כף", "כף", "למד", "מם", "מם", "נון", "נון", "סמך", "עין", "פא", "פא", "צדי", "צדי", "קוף", "ריש", "שין", "תו"};

    /**
     * יום בחודש העברי בגימטריה ("כ\"ז", "ה'") כשמות האותיות, כמו שקוראים אותו ("כף זין").
     * רק לפני שם של חודש עברי - כדי לא לפרק ראשי תיבות כמו ר"ח.
     */
    static String gematriaDay(String tok) {
        if (!DAY_GEMATRIA.matcher(tok).matches()) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tok.length(); i++) {
            char c = tok.charAt(i);
            if (c < 'א' || c > 'ת') continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(LETTER_NAMES[c - 'א']);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** מפתח קבוע לטקסט (לא תלוי בניקוד, ברווחים או בפיסוק). */
    public static String key(String sentence) {
        return join(words(sentence)).toLowerCase(Locale.ROOT);
    }
}
