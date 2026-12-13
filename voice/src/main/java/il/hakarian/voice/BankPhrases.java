package il.hakarian.voice;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * רשימת הקטעים לבנק: מפתח (בדיוק כמו ש-{@link HebrewSpeech#words} יפרק את הטקסט בזמן ריצה) וטקסט להקראה.
 * נכתב ב-Java כדי שהמפתחות ייצאו זהים למה שהקריין מחפש. tools/phrasebank/build_bank.py קורא את הפלט.
 *
 * <pre>
 *   java -cp voice-classes il.hakarian.voice.BankPhrases [extra.txt ...] &gt; phrases.tsv
 * </pre>
 * extra.txt - משפטים ושמות מהאפליקציה הראשית (tools/phrasebank/extract_app_phrases.py), שורה לכל אחד.
 * פלט: key TAB text, בלי כפילויות.
 */
public final class BankPhrases {
    private BankPhrases() {}

    static final String[] DAYS = {"ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת"};
    static final String[] HEB_MONTHS = {"תשרי", "חשוון", "כסלו", "טבת", "שבט", "אדר", "אדר א'", "אדר ב'", "ניסן",
            "אייר", "סיוון", "תמוז", "אב", "אלול"};
    static final String[] NOUNS = {"דקה", "דקות", "שעה", "שעות", "שעתיים", "שנייה", "שניות", "יום", "ימים", "יומיים",
            "שבוע", "שבועות", "שבועיים", "חודש", "חודשים", "שנה", "שנים", "הודעה", "הודעות", "תזכורת", "תזכורות", "מעלות"};
    static final String[] WORDS = {"השעה", "היום", "מחר", "אתמול", "הערב", "הלילה", "בבוקר", "בצהריים", "בערב", "בלילה",
            "בעוד", "לפני", "אחרי", "עוד", "בשעה", "עכשיו", "השבת", "בשבת", "הבאה", "פרשת", "נקודה", "עברו", "נשארו",
            "יש", "אין", "שהם", "לעומר"};

    /** כל הקטעים, לפי סדר. */
    public static Map<String, String> generate(List<String> extra) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String w : WORDS) add(out, w);
        for (String w : NOUNS) add(out, w);
        for (String w : DAYS) add(out, w);
        // שעות: "שמונה עשרה", "בשמונה עשרה", "לשמונה עשרה" + חלק הדקות
        for (int h = 0; h < 24; h++) {
            String hw = HebrewNumbers.fem(h);
            add(out, hw);
            add(out, "ב" + hw);
            add(out, "ל" + hw);
            add(out, "עד " + hw);
        }
        for (int m = 1; m < 60; m++) add(out, HebrewNumbers.minutes(m));
        // מספרים לספירה (עם ו' ובלי, זכר ונקבה) ולפני שם עצם
        for (int n = 0; n <= 100; n++) {
            add(out, HebrewNumbers.fem(n));
            add(out, HebrewNumbers.masc(n));
            add(out, "ו" + HebrewNumbers.fem(n));
            add(out, "ו" + HebrewNumbers.masc(n));
        }
        for (int n = 2; n <= 10; n++) {
            add(out, HebrewNumbers.beforeNoun(n, false));
            add(out, HebrewNumbers.beforeNoun(n, true));
        }
        // תאריך לועזי: "שלושה עשר בדצמבר אלפיים עשרים ושש"
        for (int d = 1; d <= 31; d++) add(out, HebrewNumbers.masc(d));
        for (String mo : HebrewSpeech.GREG_MONTHS) add(out, "ב" + mo);
        for (int y = 2025; y <= 2035; y++) add(out, HebrewNumbers.fem(y));
        // תאריך עברי: כ"ז בכסלו תשפ"ז
        for (int d = 1; d <= 30; d++) add(out, gematria(d));
        for (String mo : HEB_MONTHS) add(out, "ב" + mo);
        for (int y = 785; y <= 795; y++) add(out, gematria(y));
        if (extra != null) for (String e : extra) add(out, e);
        return out;
    }

    private static void add(Map<String, String> out, String text) {
        String t = text.trim();
        if (t.isEmpty()) return;
        List<String> words = HebrewSpeech.words(t);
        // כל מקטע שבין הפסקות הוא קטע נפרד (המשפט עצמו מתחבר בזמן ריצה)
        StringBuilder key = new StringBuilder();
        for (int i = 0; i <= words.size(); i++) {
            boolean end = i == words.size() || HebrewSpeech.PAUSE.equals(words.get(i));
            if (!end) {
                if (key.length() > 0) key.append(' ');
                key.append(words.get(i));
                continue;
            }
            if (key.length() > 0) {
                String k = key.toString();
                if (!out.containsKey(k)) {
                    String g = HebrewSpeech.gematriaDay(k);
                    out.put(k, g != null ? g : HebrewSpeech.spoken(k));
                }
                key.setLength(0);
            }
        }
    }

    /** כמו HebDate.gematria באפליקציה הראשית: 15 -> ט"ו, 787 -> תשפ"ז, 5 -> ה'. */
    static String gematria(int n) {
        final String[] ones = {"", "א", "ב", "ג", "ד", "ה", "ו", "ז", "ח", "ט"};
        final String[] tens = {"", "י", "כ", "ל", "מ", "נ", "ס", "ע", "פ", "צ"};
        final String[] hundreds = {"", "ק", "ר", "ש", "ת", "תק", "תר", "תש", "תת", "תתק"};
        StringBuilder sb = new StringBuilder();
        sb.append(hundreds[n / 100 % 10]);
        int r = n % 100;
        if (r == 15) sb.append("טו");
        else if (r == 16) sb.append("טז");
        else sb.append(tens[r / 10]).append(ones[r % 10]);
        String s = sb.toString();
        if (s.length() == 1) return s + "'";
        return s.substring(0, s.length() - 1) + "\"" + s.charAt(s.length() - 1);
    }

    public static void main(String[] args) throws IOException {
        List<String> extra = new java.util.ArrayList<>();
        for (String path : args) {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"));
            try {
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty() && !line.startsWith("#")) extra.add(line);
                }
            } finally {
                r.close();
            }
        }
        Writer w = new OutputStreamWriter(new FileOutputStream(java.io.FileDescriptor.out), "UTF-8");
        PrintWriter out = new PrintWriter(w);
        out.println("# key\ttext   (generated by il.hakarian.voice.BankPhrases - do not edit)");
        for (Map.Entry<String, String> e : generate(extra).entrySet()) {
            out.println(e.getKey() + "\t" + e.getValue());
        }
        out.flush();
    }
}
