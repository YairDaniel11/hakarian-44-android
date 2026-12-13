package il.hakarian.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class HebrewG2PTest {
    private static void w(String expected, String dotted) {
        assertEquals(dotted, expected, HebrewG2P.word(dotted));
    }

    @Test public void consonantsAndBegadkefat() {
        w("ʃaˈbat", "שַׁבָּת");
        w("ˈsefeʁ", "סֵפֶר");
        w("daˈkot", "דַּקּוֹת");
        w("ivˈʁit", "עִבְרִית");
        w("miʃˈpat", "מִשְׁפָּט");
        w("ʃelˈχa", "שֶׁלְּךָ");
    }

    @Test public void matresLectionis() {
        w("ʃaˈlom", "שָׁלוֹם");
        w("ʃaˈlom", "שָׁלֹום");
        w("ˈhu", "הוּא");
        w("ˈhi", "הִיא");
        w("uvaˈbokeʁ", "וּבַבֹּקֶר");
        w("haʃaˈa", "הַשָּׁעָה");
    }

    @Test public void sheva() {
        w("ʃmoˈne", "שְׁמוֹנֶה");
        w("jeʁuʃaˈlajim", "יְרוּשָׁלַיִם");
        w("veχaˈmeʃ", "וְחָמֵשׁ");
        w("limˈdu", "לִמְדוּ");
        w("tfiˈla", "תְּפִלָּה");
    }

    @Test public void stress() {
        w("ˈmeleχ", "מֶלֶךְ");
        w("ˈbokeʁ", "בֹּקֶר");
        w("kaˈtavti", "כָּתַבְתִּי");
        w("ˈʃtajim", "שְׁתַּיִם");
        w("ʁuˈaχ", "רוּחַ");
    }

    @Test public void qamatsQatanCases() {
        w("ˈkol", "כָּל");
        w("tsohoˈʁajim", "צָהֳרַיִם");
    }

    @Test public void sentenceWithPunctuation() {
        assertEquals("haʃaˈa ʃmoˈne, esˈʁe veχaˈmeʃ daˈkot.",
                HebrewG2P.phonemize("הַשָּׁעָה שְׁמוֹנֶה, עֶשְׂרֵה וְחָמֵשׁ דַּקּוֹת."));
        assertEquals("ʃaˈlom leˈχa, ˈma ʃloˈmeχ?", HebrewG2P.phonemize("שָׁלוֹם לְךָ, מָה שְׁלוֹמֵךְ?"));
    }

    /** כל הסמלים חייבים להיות במפת הפונמות של Piper, אחרת המודל יתעלם מהם. */
    @Test public void onlyPiperSymbols() {
        Set<Character> allowed = new HashSet<>();
        for (char c : "abdefhijklmnopstuvwxzʁʃʒʔχˈɡ ,.?!".toCharArray()) allowed.add(c);
        String[] samples = {"הַשָּׁעָה שְׁמוֹנֶה, עֶשְׂרֵה וְחָמֵשׁ דַּקּוֹת.", "גָ׳ז צִ׳יפְּס ז׳וּרְנָל", "יִשְׂרָאֵל!", "רוּחַ?"};
        for (String s : samples) {
            for (char c : HebrewG2P.phonemize(s).toCharArray()) assertTrue(s + ": " + c, allowed.contains(c));
        }
    }
}
