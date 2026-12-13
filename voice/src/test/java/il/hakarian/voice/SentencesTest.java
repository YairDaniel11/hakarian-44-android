package il.hakarian.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class SentencesTest {
    @Test public void splitLikeSpeaker() {
        assertEquals(Arrays.asList("השעה 18:05.", "מה שלומך?", "טוב!", "שורה שנייה;", "עוד"),
                Sentences.split("השעה 18:05. מה שלומך? טוב!\nשורה שנייה; עוד"));
        assertEquals(Arrays.asList("הטמפרטורה 23.5 מעלות."), Sentences.split("הטמפרטורה 23.5 מעלות."));
        assertEquals(Arrays.asList("השבת:", "פרשת וישב"), Sentences.split("השבת: פרשת וישב"));
    }

    @Test public void longSentenceBreaksAtCommas() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 20; i++) sb.append("חלק מספר ").append(i).append(", ");
        List<String> parts = Sentences.split(sb.toString());
        assertTrue(parts.size() > 1);
        for (String p : parts) assertTrue(p, p.length() <= Sentences.SPEAKER_MAX);
    }

    @Test public void firstChunkIsShort() {
        List<String> c = Sentences.chunks("זה משפט ארוך מאוד, שיש בו כמה חלקים, ועוד חלק אחד, ועוד חלק נוסף, "
                + "וגם חלק אחרון שסוגר את כל המשפט הארוך הזה", 30, 60);
        assertEquals("זה משפט ארוך מאוד,", c.get(0));
        for (String p : c) assertTrue(p, p.length() <= 60);
        assertEquals(3, c.size());
    }

    @Test public void ignoresEmptyAndPunctuationOnly() {
        assertEquals(Arrays.asList("שלום."), Sentences.split("  ...  \n\nשלום. !"));
    }
}
