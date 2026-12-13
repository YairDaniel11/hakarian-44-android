package il.hakarian.voice;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * המרת טקסט עברי מנוקד להגייה (IPA) בסמלים של מפת הפונמות של Piper (ʃ ʁ χ ʔ ˈ ...).
 * נכתב מאפס לפי כללי הקריאה המקובלים בעברית ישראלית; כללים פשוטים בכוונה, כדי שיהיו מהירים וצפויים.
 *
 * <p>חשוב: האימון של הקול החדש משתמש באותה מחלקה (דרך main, ראו training/prepare_saspeech.py),
 * כך שמה שהמודל למד ומה שהמכשיר שולח לו - זהה, גם כשהכללים לא מושלמים.
 *
 * <p>מה הכללים עושים:
 * <ul>
 *   <li>בג"ד כפ"ת: ב/כ/פ עם דגש - b/k/p, בלי - v/χ/f. ג' ז' צ' - dʒ ʒ tʃ.</li>
 *   <li>אמות קריאה: וֹ = o, וּ = u, ִי = i, ֵי = e; ה בסוף מילה בלי מפיק לא נשמעת.</li>
 *   <li>א ו-ע: לא נשמעות בתחילת מילה ובסוף הברה; בין תנועות - ʔ.</li>
 *   <li>שווא נע: בתחילת מילה תחת י ל מ נ ר ו, או לפני גרונית או אות זהה; שווא שני ברצף; תחת אות שזהה לבאה.</li>
 *   <li>פתח גנובה: ַח ַע ַהּ בסוף מילה - התנועה לפני העיצור.</li>
 *   <li>קמץ: o לפני חטף קמץ ובמילה כָּל; אחרת a.</li>
 *   <li>הטעמה (ˈ): מלרע, חוץ מסיומות ַיִם, תִי/תִּי, נוּ (בפועל עבר) ומילים סגוליות (שתי תנועות e/a אחרונות, כמו מֶלֶךְ, בֹּקֶר).</li>
 * </ul>
 */
public final class HebrewG2P {
    private HebrewG2P() {}

    // ניקוד
    static final char SHEVA = '\u05B0', HATAF_SEGOL = '\u05B1', HATAF_PATAH = '\u05B2', HATAF_QAMATS = '\u05B3',
            HIRIQ = '\u05B4', TSERE = '\u05B5', SEGOL = '\u05B6', PATAH = '\u05B7', QAMATS = '\u05B8',
            HOLAM = '\u05B9', HOLAM_HASER_VAV = '\u05BA', QUBUTZ = '\u05BB', DAGESH = '\u05BC', METEG = '\u05BD',
            RAFE = '\u05BF', SHIN_DOT = '\u05C1', SIN_DOT = '\u05C2', QAMATS_QATAN = '\u05C7';
    static final char GERESH = '\u05F3', MAQAF = '\u05BE';

    /** אות ומה שמעליה ומתחתיה. */
    static final class Glyph {
        char letter;
        boolean dagesh, shinDot, sinDot, geresh;
        char vowel; // 0 אם אין
        Glyph(char c) { letter = c; }
    }

    /** הטקסט כולו: מילים מופרדות ברווח, פסיק/נקודה/סימן שאלה/קריאה נשמרים. */
    public static String phonemize(String text) {
        StringBuilder out = new StringBuilder();
        StringBuilder word = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ' ';
            if (isHebrew(c) || isMark(c) || c == GERESH || (c == '\'' && word.length() > 0) || c == '"' || c == '\u05F4') {
                if (c == '\'') c = GERESH;
                if (c == '"' || c == '\u05F4') continue; // גרשיים של קיצור - האותיות נקראות כרגיל
                word.append(c);
                continue;
            }
            if (word.length() > 0) {
                String w = word(word.toString());
                if (!w.isEmpty()) {
                    if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') out.append(' ');
                    out.append(w);
                }
                word.setLength(0);
            }
            String p = punct(c);
            if (p != null && out.length() > 0) {
                int e = out.length();
                while (e > 0 && out.charAt(e - 1) == ' ') e--;
                out.setLength(e);
                if (e > 0 && ",.?!".indexOf(out.charAt(e - 1)) < 0) out.append(p);
                out.append(' ');
            } else if (c == MAQAF || c == '-') {
                if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') out.append(' ');
            }
        }
        return out.toString().trim();
    }

    private static String punct(char c) {
        switch (c) {
            case ',': case ';': case ':': case '–': case '—': return ",";
            case '.': case '…': return ".";
            case '?': return "?";
            case '!': return "!";
            default: return null;
        }
    }

    static boolean isHebrew(char c) { return c >= 'א' && c <= 'ת'; }

    static boolean isMark(char c) { return (c >= '\u0591' && c <= '\u05C7') && c != MAQAF; }

    static List<Glyph> glyphs(String w) {
        List<Glyph> gs = new ArrayList<>();
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (isHebrew(c)) {
                gs.add(new Glyph(base(c)));
                continue;
            }
            if (gs.isEmpty()) continue;
            Glyph g = gs.get(gs.size() - 1);
            switch (c) {
                case DAGESH: g.dagesh = true; break;
                case SHIN_DOT: g.shinDot = true; break;
                case SIN_DOT: g.sinDot = true; break;
                case GERESH: g.geresh = true; break;
                case HOLAM_HASER_VAV: g.vowel = HOLAM; break;
                case METEG: case RAFE: break;
                default:
                    if (c >= SHEVA && c <= QUBUTZ || c == QAMATS_QATAN) {
                        // שווא ליד תנועה אחרת (שגיאת ניקוד) - התנועה גוברת
                        if (g.vowel == 0 || g.vowel == SHEVA) g.vowel = c;
                    }
            }
        }
        return gs;
    }

    private static char base(char c) {
        switch (c) {
            case 'ך': return 'כ';
            case 'ם': return 'מ';
            case 'ן': return 'נ';
            case 'ף': return 'פ';
            case 'ץ': return 'צ';
            default: return c;
        }
    }

    /** יחידה בהגייה: עיצור או תנועה. */
    private static final class Unit {
        final String s;
        final boolean vowel;
        Unit(String s, boolean vowel) { this.s = s; this.vowel = vowel; }
    }

    /** מילה מנוקדת אחת. מחזיר "" אם אין בה אותיות. */
    public static String word(String w) {
        List<Glyph> g = glyphs(w);
        if (g.isEmpty()) return "";
        boolean dotted = false;
        for (Glyph x : g) if (x.vowel != 0 || x.dagesh || x.shinDot || x.sinDot) dotted = true;
        if (!dotted) return lettersOnly(g);
        List<Unit> u = new ArrayList<>();
        int n = g.size();
        boolean prevShevaSilent = false; // השווא הקודם היה נח (לשווא שני ברצף)
        for (int i = 0; i < n; i++) {
            Glyph c = g.get(i);
            Glyph next = i + 1 < n ? g.get(i + 1) : null;
            boolean last = i == n - 1;
            char L = c.letter;

            // ו כתנועה: חולם מלא / שורוק
            if (L == 'ו' && c.vowel == HOLAM && i > 0 && g.get(i - 1).vowel == 0) {
                u.add(new Unit("o", true));
                continue;
            }
            if (L == 'ו' && c.dagesh && (c.vowel == 0) && (i == 0 || g.get(i - 1).vowel == 0)) {
                u.add(new Unit("u", true));
                continue;
            }
            // י אם קריאה אחרי חיריק/צירה/סגול
            if (L == 'י' && c.vowel == 0 && !c.dagesh && i > 0) {
                char pv = g.get(i - 1).vowel;
                if (pv == HIRIQ || pv == TSERE || pv == SEGOL) continue;
            }
            // ו בלי סימנים אחרי אות עם חולם (הניקוד שם את החולם על האות שלפני) - אם קריאה
            if (L == 'ו' && c.vowel == 0 && !c.dagesh && i > 0 && g.get(i - 1).vowel == HOLAM) continue;
            // ה בסוף בלי מפיק, א/ע בלי תנועה - שקטות
            if (L == 'ה' && last && !c.dagesh && c.vowel == 0) continue;
            boolean vavVowelNext = next != null && next.letter == 'ו' && next.vowel != SHEVA
                    && (next.vowel == HOLAM || (next.dagesh && next.vowel == 0));
            if (L == 'ה' && c.vowel == 0 && vavVowelNext) {
                u.add(new Unit("h", false)); // הוּא, הוֹלֵךְ
                continue;
            }
            if ((L == 'א' || L == 'ע' || L == 'ה') && c.vowel == 0 && !last) continue;
            if (L == 'א' && last) continue;
            if (L == 'ע' && last && c.vowel != PATAH) continue;

            // פתח גנובה
            boolean furtive = last && c.vowel == PATAH && (L == 'ח' || L == 'ע' || (L == 'ה' && c.dagesh));
            if (furtive) {
                u.add(new Unit("a", true));
                String cons = consonant(c, i, g);
                if (!cons.isEmpty()) u.add(new Unit(cons, false));
                continue;
            }

            String cons = consonant(c, i, g);
            // א/ע עם תנועה אחרי תנועה: בדיבור רגיל לא נשמעות (קְרִיאָה = kʁia)
            if (cons.equals("ʔ") && !u.isEmpty() && u.get(u.size() - 1).vowel) cons = "";
            if (!cons.isEmpty()) {
                // דגש חזק לא מכפיל בעברית ישראלית - עיצור אחד
                u.add(new Unit(cons, false));
            }

            String v = vowel(c, i, g);
            if (c.vowel == SHEVA) {
                boolean vocal = shevaVocal(i, g, prevShevaSilent);
                prevShevaSilent = !vocal;
                if (vocal) u.add(new Unit("e", true));
                continue;
            }
            prevShevaSilent = false;
            if (v != null) u.add(new Unit(v, true));
        }
        return stress(u, g);
    }

    private static String consonant(Glyph c, int i, List<Glyph> g) {
        char L = c.letter;
        switch (L) {
            case 'א': case 'ע': return i == 0 ? "" : "ʔ";
            case 'ב': return c.dagesh ? "b" : "v";
            case 'ג': return c.geresh ? "dʒ" : "ɡ";
            case 'ד': return "d";
            case 'ה': return "h";
            case 'ו': return "v";
            case 'ז': return c.geresh ? "ʒ" : "z";
            case 'ח': return "χ";
            case 'ט': return "t";
            case 'י': return "j";
            case 'כ': return c.dagesh ? "k" : "χ";
            case 'ל': return "l";
            case 'מ': return "m";
            case 'נ': return "n";
            case 'ס': return "s";
            case 'פ': return c.dagesh ? "p" : "f";
            case 'צ': return c.geresh ? "tʃ" : "ts";
            case 'ק': return "k";
            case 'ר': return "ʁ";
            case 'ש': return c.sinDot ? "s" : "ʃ";
            case 'ת': return "t";
            default: return "";
        }
    }

    private static String vowel(Glyph c, int i, List<Glyph> g) {
        switch (c.vowel) {
            case PATAH: case HATAF_PATAH: return "a";
            case QAMATS: {
                Glyph next = i + 1 < g.size() ? g.get(i + 1) : null;
                if (next != null && next.vowel == HATAF_QAMATS) return "o";
                if (c.letter == 'כ' && g.size() == 2 && g.get(1).letter == 'ל' && g.get(1).vowel == 0) return "o";
                return "a";
            }
            case QAMATS_QATAN: case HATAF_QAMATS: case HOLAM: return "o";
            case SEGOL: case TSERE: case HATAF_SEGOL: return "e";
            case HIRIQ: return "i";
            case QUBUTZ: return "u";
            default: return null;
        }
    }

    private static boolean shevaVocal(int i, List<Glyph> g, boolean prevShevaSilent) {
        int n = g.size();
        if (i == n - 1) return false;
        Glyph c = g.get(i), next = g.get(i + 1);
        // לפני ו/י שהן תנועה (וּ / ִי לא חלות כאן) - כרגיל
        if (i == 0) {
            char L = c.letter;
            if ("ילמנרו".indexOf(L) >= 0) return true;
            if ("אהחע".indexOf(next.letter) >= 0) return true;
            return next.letter == L;
        }
        // שתי אותיות זהות: הראשונה נשמעת עם e
        if (next.letter == c.letter) return true;
        // שווא שני ברצף (הראשון היה נח) - נע; אבל לא לפני סוף המילה
        if (prevShevaSilent && i >= 1 && g.get(i - 1).vowel == SHEVA) return true;
        return false;
    }

    /** מילה בלי ניקוד בכלל: הגייה גסה לפי אותיות (עדיף על כלום). */
    private static String lettersOnly(List<Glyph> g) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < g.size(); i++) {
            Glyph c = g.get(i);
            boolean last = i == g.size() - 1;
            if (c.letter == 'ו') { sb.append(i == 0 ? "ve" : "o"); continue; }
            if (c.letter == 'י') { sb.append(i == 0 ? "j" : "i"); continue; }
            if (c.letter == 'א' || c.letter == 'ע') { if (!last && i > 0) sb.append('a'); continue; }
            if (c.letter == 'ה' && last) { sb.append('a'); continue; }
            Glyph fake = new Glyph(c.letter);
            fake.geresh = c.geresh;
            fake.dagesh = i == 0;
            sb.append(consonant(fake, i, g));
            if (!last && i + 1 < g.size() && "ויאה".indexOf(g.get(i + 1).letter) < 0) sb.append('a');
        }
        return sb.toString();
    }

    /** מוסיף ˈ לפני ההברה המוטעמת ומחבר. */
    private static String stress(List<Unit> u, List<Glyph> g) {
        List<Integer> vowels = new ArrayList<>();
        for (int i = 0; i < u.size(); i++) if (u.get(i).vowel) vowels.add(i);
        StringBuilder sb = new StringBuilder();
        if (vowels.isEmpty()) {
            for (Unit x : u) sb.append(x.s);
            return sb.toString();
        }
        int target = vowels.size() - 1;
        if (vowels.size() >= 2 && penultimate(u, vowels, g)) target = vowels.size() - 2;
        int v = vowels.get(target);
        // עיצור פותח אחד לפני התנועה (או כל העיצורים בתחילת המילה)
        int start = v;
        if (start > 0 && !u.get(start - 1).vowel) start--;
        boolean onlyConsonantsBefore = true;
        for (int i = 0; i < start; i++) if (u.get(i).vowel) onlyConsonantsBefore = false;
        if (onlyConsonantsBefore) start = 0;
        for (int i = 0; i < u.size(); i++) {
            if (i == start) sb.append('ˈ');
            sb.append(u.get(i).s);
        }
        return sb.toString();
    }

    private static boolean penultimate(List<Unit> u, List<Integer> vowels, List<Glyph> g) {
        int n = g.size();
        String lastV = u.get(vowels.get(vowels.size() - 1)).s;
        String prevV = u.get(vowels.get(vowels.size() - 2)).s;
        boolean endsWithConsonant = !u.get(u.size() - 1).vowel;
        // -ַיִם (זוגי)
        if (n >= 3 && g.get(n - 1).letter == 'מ' && g.get(n - 2).letter == 'י' && g.get(n - 2).vowel == HIRIQ
                && g.get(n - 3).vowel == PATAH) return true;
        // -תִי / -נוּ (עבר)
        if (n >= 3 && g.get(n - 1).letter == 'י' && g.get(n - 2).letter == 'ת' && g.get(n - 2).vowel == HIRIQ
                && g.get(n - 3).vowel == SHEVA) return true;
        if (n >= 3 && g.get(n - 1).letter == 'ו' && g.get(n - 1).dagesh && g.get(n - 2).letter == 'נ'
                && g.get(n - 3).vowel == SHEVA) return true;
        // סגוליים: מֶלֶךְ, סֵפֶר, בֹּקֶר
        if (endsWithConsonant && lastV.equals("e") && segolate(g)) return true;
        if (endsWithConsonant && lastV.equals("a") && prevV.equals("a") && n >= 3
                && g.get(n - 2).vowel == PATAH && "חע".indexOf(g.get(n - 2).letter) >= 0) return true;
        return false;
    }

    /** שתי ההברות האחרונות: תנועה, עיצור עם סגול, עיצור סופי בלי תנועה. */
    private static boolean segolate(List<Glyph> g) {
        int n = g.size();
        if (n < 3) return false;
        Glyph lastG = g.get(n - 1), mid = g.get(n - 2), first = g.get(n - 3);
        if (lastG.vowel != 0 && lastG.vowel != SHEVA) return false;
        if (mid.vowel != SEGOL && mid.vowel != PATAH) return false;
        char fv = first.vowel;
        return fv == SEGOL || fv == TSERE || fv == HOLAM || fv == PATAH || fv == QAMATS;
    }

    /**
     * שורת פקודה לאימון: כל שורה בקלט היא "מזהה|טקסט מנוקד" (או רק טקסט), והפלט "מזהה|הגייה".
     * <pre>java -cp voice-classes il.hakarian.voice.HebrewG2P &lt; metadata_dotted.csv &gt; metadata_phonemes.csv</pre>
     */
    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        PrintWriter out = new PrintWriter(new OutputStreamWriter(System.out, "UTF-8"));
        String line;
        while ((line = in.readLine()) != null) {
            int bar = line.lastIndexOf('|');
            if (bar >= 0) out.println(line.substring(0, bar) + "|" + phonemize(line.substring(bar + 1)));
            else out.println(phonemize(line));
        }
        out.flush();
    }
}
