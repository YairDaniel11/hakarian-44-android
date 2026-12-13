package il.hakarian.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;

import org.junit.Test;

public class HebrewSpeechTest {
    @Test public void time() {
        assertEquals(Arrays.asList("השעה", "שמונה", "עשרה", "וחמש", "דקות"), HebrewSpeech.words("השעה 18:05"));
        assertEquals(Arrays.asList("בשבע", "בבוקר"), HebrewSpeech.words("ב-7:00 בבוקר"));
    }

    @Test public void zmanimSentenceFromTheApp() {
        assertEquals("שקיעת החמה היום בשמונה עשרה ושלושים ושתיים, בעוד שעה ועשר דקות",
                HebrewSpeech.spoken("שקיעת החמה היום ב18:32, בעוד שעה ו-10 דקות"));
    }

    @Test public void gregorianDate() {
        assertEquals("היום יום ראשון, שלושה עשר בדצמבר אלפיים עשרים ושש",
                HebrewSpeech.spoken("היום יום ראשון, 13 בדצמבר 2026"));
        assertEquals("שלושה עשר בדצמבר אלפיים עשרים ושש", HebrewSpeech.spoken("13.12.2026"));
    }

    @Test public void genderFromNoun() {
        assertEquals("יש שלוש הודעות חדשות", HebrewSpeech.spoken("יש 3 הודעות חדשות"));
        assertEquals("נשארו שתי שעות", HebrewSpeech.spoken("נשארו 2 שעות"));
        assertEquals("הטמפרטורה עשרים ושלוש נקודה חמש מעלות", HebrewSpeech.spoken("הטמפרטורה 23.5 מעלות"));
    }

    @Test public void hebrewDateKeepsGematriaTokenButSpeaksLetters() {
        assertEquals(Arrays.asList("כ\"ז", "בכסלו", "תשפ\"ז"), HebrewSpeech.words("כ״ז בכסלו תשפ״ז"));
        assertEquals("כף זין בכסלו תשפ\"ז", HebrewSpeech.spoken("כ״ז בכסלו תשפ״ז"));
        assertEquals("טית וו בשבט", HebrewSpeech.spoken("ט\"ו בשבט"));
        // ראשי תיבות שאינם יום בחודש לא מתפרקים
        assertNull(HebrewSpeech.gematriaDay("ר\"ח"));
    }

    @Test public void keyIgnoresNiqqudAndPunctuation() {
        assertEquals(HebrewSpeech.key("הַשָּׁעָה 18:05."), HebrewSpeech.key("השעה  18:05"));
        assertEquals("השבת , פרשת וישב", HebrewSpeech.key("השבת: פרשת וישב"));
    }
}
