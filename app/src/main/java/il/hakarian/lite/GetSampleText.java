package il.hakarian.lite;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;

/** המשפט של "האזן לדוגמה" בהגדרות "טקסט לדיבור". */
public final class GetSampleText extends Activity {
    static final String SAMPLE = "שלום. השעה שמונה עשרה וחמש דקות.";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent data = new Intent();
        data.putExtra(TextToSpeech.Engine.EXTRA_SAMPLE_TEXT, SAMPLE);
        // ההגדרות בודקות שקוד התוצאה הוא LANG_AVAILABLE
        setResult(TextToSpeech.LANG_AVAILABLE, data);
        finish();
    }
}
