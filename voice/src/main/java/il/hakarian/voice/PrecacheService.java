package il.hakarian.voice;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.util.Calendar;

/**
 * ההכנה בלילה באנדרואיד 4.4 (שם אין JobScheduler): ההתראה מפעילה את השירות, והוא מחזיק wake lock
 * חלקי בזמן העבודה. אם המכשיר לא בטעינה או שהמסך דולק - מתזמן ניסיון חוזר ויוצא.
 */
public final class PrecacheService extends Service {
    private static final String TAG = "HakarianPrecache";
    private Thread worker;

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        if (worker != null && worker.isAlive()) return START_NOT_STICKY;
        final Context app = getApplicationContext();
        if (!PrecacheScheduler.goodTime(app)) {
            PrecacheScheduler.scheduleAlarm(app, PrecacheScheduler.retryTime(Calendar.getInstance()), false);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        final int id = startId;
        worker = new Thread(new Runnable() {
            @Override public void run() {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG);
                wl.acquire(60L * 60 * 1000);
                try {
                    Log.i(TAG, "done: " + PrecacheRunner.run(app, null));
                } catch (Throwable t) {
                    Log.w(TAG, "precache failed", t);
                } finally {
                    if (wl.isHeld()) wl.release();
                    // ההתראה היומית ממשיכה; אם זה היה ניסיון חוזר חד-פעמי, מחזירים את היומית
                    PrecacheScheduler.scheduleAlarm(app, PrecacheScheduler.nextStart(Calendar.getInstance()), true);
                    stopSelf(id);
                }
            }
        }, "hakarian-precache");
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
        return START_NOT_STICKY;
    }
}
