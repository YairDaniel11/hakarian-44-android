package il.hakarian.voice;

/** מספרים במילים בעברית מדוברת (0 עד 999,999), בזכר או בנקבה. */
public final class HebrewNumbers {
    private HebrewNumbers() {}

    static final String[] FEM = {"אפס", "אחת", "שתיים", "שלוש", "ארבע", "חמש", "שש", "שבע", "שמונה", "תשע", "עשר",
            "אחת עשרה", "שתים עשרה", "שלוש עשרה", "ארבע עשרה", "חמש עשרה", "שש עשרה", "שבע עשרה", "שמונה עשרה",
            "תשע עשרה"};
    static final String[] MASC = {"אפס", "אחד", "שניים", "שלושה", "ארבעה", "חמישה", "שישה", "שבעה", "שמונה", "תשעה",
            "עשרה", "אחד עשר", "שנים עשר", "שלושה עשר", "ארבעה עשר", "חמישה עשר", "שישה עשר", "שבעה עשר",
            "שמונה עשר", "תשעה עשר"};
    static final String[] TENS = {"", "", "עשרים", "שלושים", "ארבעים", "חמישים", "שישים", "שבעים", "שמונים", "תשעים"};
    private static final String[] THOUSANDS = {"", "אלף", "אלפיים", "שלושת אלפים", "ארבעת אלפים", "חמשת אלפים",
            "ששת אלפים", "שבעת אלפים", "שמונת אלפים", "תשעת אלפים", "עשרת אלפים"};

    public static String fem(int n) { return words(n, false); }

    public static String masc(int n) { return words(n, true); }

    /** המספר במילים. 125 -> "מאה עשרים וחמש", 2026 -> "אלפיים עשרים ושש". */
    public static String words(int n, boolean masc) {
        if (n < 0) return "מינוס " + words(-n, masc);
        if (n == 0) return "אפס";
        if (n > 999999) return Integer.toString(n);
        String th = thousands(n / 1000);
        String hu = hundreds((n / 1000 > 0 ? n % 1000 : n) / 100);
        int rest = n % 100;
        String re = rest == 0 ? "" : below100(rest, masc);
        // "ו" לפני החלק האחרון, אלא אם כבר יש "ו" בתוכו (עשרים וחמש)
        boolean restHasVav = rest > 20 && rest % 10 != 0;
        StringBuilder sb = new StringBuilder();
        String[] parts = {th, hu, re};
        int last = -1, count = 0;
        for (int i = 0; i < parts.length; i++) if (parts[i].length() > 0) { last = i; count++; }
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].length() == 0) continue;
            if (sb.length() > 0) sb.append(' ');
            if (i == last && count > 1 && !(i == 2 && restHasVav)) sb.append('ו');
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    private static String below100(int n, boolean masc) {
        if (n < 20) return (masc ? MASC : FEM)[n];
        int u = n % 10;
        return u == 0 ? TENS[n / 10] : TENS[n / 10] + " ו" + (masc ? MASC : FEM)[u];
    }

    private static String hundreds(int h) {
        if (h == 0) return "";
        if (h == 1) return "מאה";
        if (h == 2) return "מאתיים";
        return FEM[h] + " מאות";
    }

    private static String thousands(int t) {
        if (t == 0) return "";
        if (t <= 10) return THOUSANDS[t];
        return words(t, true) + " אלף";
    }

    /** לפני שם עצם: 2 בצורת סמיכות (שתי דקות, שני ימים); השאר כמו words. */
    public static String beforeNoun(int n, boolean masc) {
        if (n == 2) return masc ? "שני" : "שתי";
        return words(n, masc);
    }

    /** שעה מספרית 0-23 ודקות, כמו שאומרים שעון דיגיטלי: "שמונה עשרה ושלושים ושתיים", "שבע ורבע". */
    public static String clock(int h, int m) {
        return m == 0 ? fem(h) : fem(h) + " " + minutes(m);
    }

    /** החלק של הדקות בשעה: "ורבע", "וחצי", "ודקה", "ושתי דקות", "וחמש דקות" (עד 10), "ועשרים ושלוש". */
    public static String minutes(int m) {
        if (m == 15) return "ורבע";
        if (m == 30) return "וחצי";
        if (m == 1) return "ודקה";
        if (m == 2) return "ושתי דקות";
        if (m >= 3 && m <= 10) return "ו" + FEM[m] + " דקות";
        return "ו" + fem(m);
    }
}
