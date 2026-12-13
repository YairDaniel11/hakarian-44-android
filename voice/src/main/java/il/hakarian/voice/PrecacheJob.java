package il.hakarian.voice;

import android.annotation.TargetApi;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.util.Log;

/** ההכנה בלילה מאנדרואיד 5: המערכת מפעילה כשהמכשיר בטעינה ולא בשימוש, ומבטלת כשזה מפסיק. */
@TargetApi(21)
public final class PrecacheJob extends JobService {
    private static final String TAG = "HakarianPrecache";
    private volatile boolean cancelled;
    private Thread worker;

    @Override public boolean onStartJob(final JobParameters params) {
        cancelled = false;
        worker = new Thread(new Runnable() {
            @Override public void run() {
                boolean reschedule = false;
                try {
                    Precache.Result r = PrecacheRunner.run(getApplicationContext(), new Precache.Condition() {
                        @Override public boolean keepGoing() { return !cancelled; }
                    });
                    Log.i(TAG, "done: " + r);
                    reschedule = r.stoppedEarly;
                } catch (Throwable t) {
                    Log.w(TAG, "precache failed", t);
                }
                jobFinished(params, reschedule);
            }
        }, "hakarian-precache");
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        cancelled = true;
        return true;
    }
}
