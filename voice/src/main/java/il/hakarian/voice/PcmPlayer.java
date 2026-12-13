package il.hakarian.voice;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/**
 * השמעת PCM ב-AudioTrack במצב זרימה (עובד מאנדרואיד 4.4). ה-AudioTrack נשאר פתוח בין הקראות
 * (פתיחה שלו לוקחת זמן במכשירים חלשים) ונוצר מחדש רק כשקצב הדגימה משתנה.
 */
public final class PcmPlayer implements AudioSink {
    private static final int WRITE_FRAMES = 1024;

    private final int streamType;
    /** volatile: stop() קורא אותו בלי מנעול, כי drain() מחזיק את המנעול בזמן ההמתנה. */
    private volatile AudioTrack track;
    private int rate;
    private int bufferFrames;
    /** כמה דגימות אמיתיות נכתבו מאז הניקוי האחרון (לחישוב סוף ההשמעה). */
    private long written;
    private volatile boolean stopped;
    private float volume = 1f;

    /** streamType: למשל AudioManager.STREAM_MUSIC (מה שהאפליקציה מבקשת עליו audio focus). */
    public PcmPlayer(int streamType) {
        this.streamType = streamType;
    }

    public PcmPlayer() {
        this(AudioManager.STREAM_MUSIC);
    }

    @SuppressWarnings("deprecation")
    public synchronized void setVolume(float v) {
        volume = v;
        if (track != null) track.setStereoVolume(v, v);
    }

    @Override public synchronized void begin() {
        stopped = false;
        written = 0;
    }

    @Override public boolean write(short[] pcm, int sampleRate) throws InterruptedException {
        AudioTrack t;
        synchronized (this) {
            if (stopped) return false;
            if (track == null || rate != sampleRate) {
                if (track != null && !drainLocked()) return false;
                open(sampleRate);
            }
            t = track;
            if (t.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) t.play();
        }
        int off = 0;
        while (off < pcm.length) {
            if (stopped) return false;
            if (Thread.interrupted()) throw new InterruptedException();
            int n = Math.min(WRITE_FRAMES, pcm.length - off);
            int r = t.write(pcm, off, n);
            if (r < 0) return false;
            if (r == 0) Thread.sleep(5);
            off += r;
            synchronized (this) {
                written += r;
            }
        }
        return !stopped;
    }

    @Override public synchronized boolean drain() throws InterruptedException {
        return drainLocked();
    }

    private boolean drainLocked() throws InterruptedException {
        AudioTrack t = track;
        if (t == null || written == 0) return !stopped;
        long target = written;
        // שקט בגודל החוצץ: AudioTrack במצב זרימה לא תמיד מתחיל לנגן חוצץ שלא התמלא
        short[] pad = new short[bufferFrames];
        if (t.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) t.play();
        int off = 0;
        while (off < pad.length && !stopped) {
            int r = t.write(pad, off, pad.length - off);
            if (r <= 0) break;
            off += r;
        }
        long deadline = System.currentTimeMillis() + target * 1000L / rate + 1500;
        while (!stopped) {
            long head = t.getPlaybackHeadPosition() & 0xffffffffL;
            if (head >= target) break;
            if (System.currentTimeMillis() > deadline) break;
            Thread.sleep(10);
        }
        if (stopped) return false;
        t.pause();
        t.flush();
        written = 0;
        return true;
    }

    @Override public void stop() {
        stopped = true;
        AudioTrack t = track;
        if (t != null) {
            try {
                t.pause();
                t.flush();
            } catch (IllegalStateException ignored) {
                // כבר שוחרר
            }
        }
    }

    @Override public synchronized void release() {
        stopped = true;
        if (track != null) {
            track.release();
            track = null;
        }
    }

    @SuppressWarnings("deprecation")
    private void open(int sampleRate) {
        if (track != null) track.release();
        int min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        // חוצץ של כ-150 מ"ש לפחות: מספיק נגד גמגום כשהמפיק מסנתז במקביל, לא מעכב את תחילת הדיבור
        int bytes = Math.max(min, sampleRate * 2 * 150 / 1000);
        track = new AudioTrack(streamType, sampleRate, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT, bytes, AudioTrack.MODE_STREAM);
        track.setStereoVolume(volume, volume);
        rate = sampleRate;
        bufferFrames = bytes / 2;
        written = 0;
    }
}
