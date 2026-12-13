package il.hakarian.lite;

import android.media.AudioFormat;
import android.speech.tts.SynthesisCallback;
import android.speech.tts.SynthesisRequest;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeechService;

import il.hakarian.voice.HebrewSpeech;
import il.hakarian.voice.Pcm;
import il.hakarian.voice.Sentences;
import il.hakarian.voice.VoiceStack;

import java.util.List;

/**
 * הקריין כמנוע דיבור של המערכת: כל אפליקציה (גם העוזר האישי) יכולה לבחור בו
 * בהגדרות "טקסט לדיבור" או ב-new TextToSpeech(ctx, listener, "il.hakarian.lite").
 *
 * לכל משפט: בנק המשפטים → מטמון → סינתזה במקטעים (המקטע הראשון יוצא מיד).
 * בקצב דיבור שונה מהרגיל לא משתמשים בבנק ובמטמון (הם הוקלטו בקצב הרגיל).
 */
public final class HakarianTtsService extends TextToSpeechService {
    private static final String LANG = "heb", COUNTRY = "ISR";
    private static final int SENTENCE_PAUSE_MS = 170;

    private volatile boolean stopped;
    private VoiceStack stack;

    @Override
    public void onCreate() {
        super.onCreate();
        VoiceHolder.registerPrecache();
    }

    private static boolean hebrew(String lang) {
        if (lang == null) return false;
        String l = lang.toLowerCase();
        return l.equals("heb") || l.equals("he") || l.equals("iw");
    }

    @Override
    protected int onIsLanguageAvailable(String lang, String country, String variant) {
        if (!hebrew(lang)) return TextToSpeech.LANG_NOT_SUPPORTED;
        if (country == null || country.isEmpty()) return TextToSpeech.LANG_AVAILABLE;
        return COUNTRY.equalsIgnoreCase(country) || "IL".equalsIgnoreCase(country)
                ? TextToSpeech.LANG_COUNTRY_AVAILABLE : TextToSpeech.LANG_AVAILABLE;
    }

    @Override
    protected String[] onGetLanguage() {
        return new String[]{LANG, COUNTRY, ""};
    }

    @Override
    protected int onLoadLanguage(String lang, String country, String variant) {
        int r = onIsLanguageAvailable(lang, country, variant);
        if (r >= TextToSpeech.LANG_AVAILABLE) stack = VoiceHolder.get(this);
        return r;
    }

    @Override
    protected void onStop() {
        stopped = true;
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onSynthesizeText(SynthesisRequest request, final SynthesisCallback cb) {
        stopped = false;
        if (stack == null) stack = VoiceHolder.get(this);
        final VoiceStack vs = stack;
        String text = request.getText();
        if (text == null || text.trim().isEmpty()) {
            cb.start(22050, AudioFormat.ENCODING_PCM_16BIT, 1);
            cb.done();
            return;
        }
        // 100 = קצב רגיל. Piper: length_scale גדול = לאט.
        int speechRate = Math.max(30, Math.min(400, request.getSpeechRate()));
        final boolean normalRate = speechRate >= 90 && speechRate <= 110;
        final float lengthMul = 100f / speechRate;

        PiperSynth synth = VoiceHolder.synth();
        final int rate = synth != null ? synth.sampleRate()
                : vs.bank != null ? vs.bank.sampleRate() : 22050;
        if (cb.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return;

        List<String> sentences = Sentences.split(text);
        boolean any = false;
        for (int i = 0; i < sentences.size() && !stopped; i++) {
            String s = sentences.get(i);
            if (any && !write(cb, Pcm.silence(rate, SENTENCE_PAUSE_MS))) return;
            boolean ok = false;
            if (normalRate) {
                int[] r = new int[1];
                short[] a = vs.ready(s, r);
                if (a != null) {
                    ok = write(cb, r[0] == rate ? a : Pcm.resample(a, r[0], rate));
                } else {
                    ok = vs.synthesize(s, new VoiceStack.ChunkSink() {
                        boolean first = true;
                        @Override public boolean chunk(short[] pcm, int sr) {
                            if (stopped) return false;
                            if (!first && !write(cb, Pcm.silence(rate, VoiceStack.GAP_MS))) return false;
                            first = false;
                            return write(cb, sr == rate ? pcm : Pcm.resample(pcm, sr, rate));
                        }
                    });
                }
            } else if (synth != null) {
                ok = synthAtRate(synth, s, lengthMul, rate, cb);
            }
            if (stopped) break;
            if (!ok) {
                cb.error();
                return;
            }
            any = true;
        }
        if (!stopped) cb.done();
    }

    /** קצב לא רגיל: ישר מהמנוע, בלי מטמון. */
    private boolean synthAtRate(PiperSynth synth, String sentence, float lengthMul, int rate, SynthesisCallback cb) {
        List<String> chunks = Sentences.chunks(HebrewSpeech.spoken(sentence), VoiceStack.FIRST_CHUNK, VoiceStack.CHUNK);
        boolean first = true;
        for (String c : chunks) {
            if (stopped) return false;
            short[] a = synth.synth(c, lengthMul);
            if (a == null || a.length == 0) return false;
            if (!first && !write(cb, Pcm.silence(rate, VoiceStack.GAP_MS))) return false;
            first = false;
            if (!write(cb, a)) return false;
        }
        return !chunks.isEmpty();
    }

    /** כותב PCM 16 ביט (little endian) בגושים שהמערכת מקבלת. */
    private boolean write(SynthesisCallback cb, short[] pcm) {
        int max = Math.max(2, cb.getMaxBufferSize() & ~1);
        byte[] buf = new byte[Math.min(max, pcm.length * 2)];
        int i = 0;
        while (i < pcm.length) {
            if (stopped) return false;
            int n = Math.min(buf.length / 2, pcm.length - i);
            for (int j = 0; j < n; j++) {
                short v = pcm[i + j];
                buf[2 * j] = (byte) v;
                buf[2 * j + 1] = (byte) (v >> 8);
            }
            if (cb.audioAvailable(buf, 0, n * 2) != TextToSpeech.SUCCESS) return false;
            i += n;
        }
        return true;
    }
}
