package il.hakarian.voice;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HebrewNumbersTest {
    @Test public void feminine() {
        assertEquals("אפס", HebrewNumbers.fem(0));
        assertEquals("אחת", HebrewNumbers.fem(1));
        assertEquals("שתיים", HebrewNumbers.fem(2));
        assertEquals("אחת עשרה", HebrewNumbers.fem(11));
        assertEquals("עשרים ואחת", HebrewNumbers.fem(21));
        assertEquals("מאה עשרים וחמש", HebrewNumbers.fem(125));
        assertEquals("מאתיים", HebrewNumbers.fem(200));
        assertEquals("אלפיים עשרים ושש", HebrewNumbers.fem(2026));
        assertEquals("חמשת אלפים שבע מאות שמונים ושבע", HebrewNumbers.fem(5787));
    }

    @Test public void masculine() {
        assertEquals("אחד", HebrewNumbers.masc(1));
        assertEquals("שלושה עשר", HebrewNumbers.masc(13));
        assertEquals("עשרים ושישה", HebrewNumbers.masc(26));
        assertEquals("מאה ואחד", HebrewNumbers.masc(101));
    }

    @Test public void clock() {
        assertEquals("שבע", HebrewNumbers.clock(7, 0));
        assertEquals("שבע ודקה", HebrewNumbers.clock(7, 1));
        assertEquals("שבע ושתי דקות", HebrewNumbers.clock(7, 2));
        assertEquals("שבע וחמש דקות", HebrewNumbers.clock(7, 5));
        assertEquals("שבע ורבע", HebrewNumbers.clock(7, 15));
        assertEquals("שבע ועשרים", HebrewNumbers.clock(7, 20));
        assertEquals("שבע וחצי", HebrewNumbers.clock(7, 30));
        assertEquals("שמונה עשרה ושלושים ושתיים", HebrewNumbers.clock(18, 32));
    }
}
