package il.hakarian.voice;

import android.annotation.TargetApi;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * תזמון ההכנה בלילה, וחיבור בין האפליקציה לשירות.
 *
 * <p>האפליקציה עושה שלושה דברים:
 * <ol>
 *   <li>ב-Application.onCreate: {@link #setFactory} - איך לפתוח את הבנק, המטמון והמנוע
 *       (השירות רץ גם כשאין Activity פתוחה, ולכן לא ב-Activity);</li>
 *   <li>בכל פעם שמשתנה מה שצפוי להיאמר מחר: {@link #setTexts};</li>
 *   <li>בכל הפעלה של האפליקציה: {@link #schedule} (בטוח לקרוא שוב ושוב).</li>
 * </ol>
 * אנדרואיד 5 ומעלה: JobScheduler עם "בטעינה" ו"המכשיר לא בשימוש".
 * אנדרואיד 4.4: התראה יומית סביב 02:30; אם המכשיר לא בטעינה, ניסיון חוזר כל שעה עד 06:00.
 * אחרי הפעלה מחדש של המכשיר התזמון חוזר בהפעלה הבאה של האפליקציה (אין כאן הרשאת BOOT_COMPLETED).
 */
public final class PrecacheScheduler {
    private PrecacheScheduler() {}

    public interface Factory {
        /**
         * פותח את הבנק, המטמון והמנוע. נקרא מתהליכון רקע.
         * החזירו מופע משותף (אותו מנוע שהקריין משתמש בו): שני מודלים בזיכרון של 512MB לא יחזיקו.
         */
        VoiceStack open(Context context) throws IOException;
    }

    static final int JOB_ID = 0x4b5243; // "KRC"
    static final String TEXTS_FILE = "hakarian-precache.txt";
    static final int START_HOUR = 2, START_MINUTE = 30, LAST_HOUR = 6;

    private static volatile Factory factory;

    public static void setFactory(Factory f) {
        factory = f;
    }

    static Factory factory() {
        return factory;
    }

    /** המשפטים להכנה (מחליף את הרשימה הקודמת). שורה לכל טקסט. */
    public static synchronized void setTexts(Context context, List<String> texts) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String t : texts) {
            if (t == null) continue;
            String one = t.replace('\n', ' ').replace('\r', ' ').trim();
            if (!one.isEmpty()) sb.append(one).append('\n');
        }
        File f = new File(context.getFilesDir(), TEXTS_FILE);
        File tmp = new File(context.getFilesDir(), TEXTS_FILE + ".tmp");
        OutputStream out = new FileOutputStream(tmp);
        try {
            out.write(sb.toString().getBytes("UTF-8"));
        } finally {
            out.close();
        }
        if (!tmp.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            if (!tmp.renameTo(f)) throw new IOException("rename failed");
        }
    }

    static synchronized List<String> texts(Context context) {
        List<String> res = new ArrayList<>();
        File f = new File(context.getFilesDir(), TEXTS_FILE);
        if (!f.isFile()) return res;
        try {
            byte[] b = new byte[(int) Math.min(f.length(), 4 * 1024 * 1024)];
            InputStream in = new FileInputStream(f);
            try {
                int off = 0;
                while (off < b.length) {
                    int r = in.read(b, off, b.length - off);
                    if (r < 0) break;
                    off += r;
                }
            } finally {
                in.close();
            }
            for (String line : new String(b, "UTF-8").split("\n")) {
                if (!line.trim().isEmpty()) res.add(line.trim());
            }
        } catch (IOException ignored) {
            // אין רשימה - אין מה להכין
        }
        return res;
    }

    public static void schedule(Context context) {
        if (Build.VERSION.SDK_INT >= 21) scheduleJob(context);
        else scheduleAlarm(context, nextStart(Calendar.getInstance()), true);
    }

    public static void cancel(Context context) {
        if (Build.VERSION.SDK_INT >= 21) {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(JOB_ID);
        }
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmIntent(context));
    }

    @TargetApi(21)
    private static void scheduleJob(Context context) {
        JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == JOB_ID) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, PrecacheJob.class))
                .setRequiresCharging(true)
                .setRequiresDeviceIdle(true)
                .setPeriodic(AlarmManager.INTERVAL_HALF_DAY)
                .build();
        js.schedule(job);
    }

    /** הזמן הבא של 02:30 אחרי now. */
    static long nextStart(Calendar now) {
        Calendar c = (Calendar) now.clone();
        c.set(Calendar.HOUR_OF_DAY, START_HOUR);
        c.set(Calendar.MINUTE, START_MINUTE);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (!c.after(now)) c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    /** ניסיון חוזר בעוד שעה, אם זה עדיין בתוך חלון הלילה; אחרת הלילה הבא. */
    static long retryTime(Calendar now) {
        Calendar c = (Calendar) now.clone();
        c.add(Calendar.HOUR_OF_DAY, 1);
        int h = c.get(Calendar.HOUR_OF_DAY);
        if (h >= START_HOUR && h < LAST_HOUR && c.get(Calendar.DAY_OF_MONTH) == now.get(Calendar.DAY_OF_MONTH)) {
            return c.getTimeInMillis();
        }
        return nextStart(now);
    }

    static void scheduleAlarm(Context context, long at, boolean repeatingDaily) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = alarmIntent(context);
        if (repeatingDaily) {
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, at, AlarmManager.INTERVAL_DAY, pi);
        } else {
            am.set(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    private static PendingIntent alarmIntent(Context context) {
        Intent i = new Intent(context, PrecacheService.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= 0x04000000; // FLAG_IMMUTABLE
        return PendingIntent.getService(context, JOB_ID, i, flags);
    }

    /** בטעינה ומסך כבוי. */
    @SuppressWarnings("deprecation")
    static boolean goodTime(Context context) {
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        boolean charging = battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        boolean screenOn = pm == null || (Build.VERSION.SDK_INT >= 20 ? pm.isInteractive() : pm.isScreenOn());
        return charging && !screenOn;
    }
}
