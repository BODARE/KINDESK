package app.kindesk;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.List;

/**
 * Shows "Meeting in 10 minutes" notifications for scheduled meetings, with Start and Join buttons.
 * Runs on the phone only; nothing is sent anywhere.
 */
public class ReminderReceiver extends BroadcastReceiver {

    static final String ACTION_REMIND = "app.kindesk.REMIND";
    private static final String CHANNEL = "kindesk-reminders";

    @Override
    public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        if (ACTION_REMIND.equals(intent.getAction())) {
            SharedPreferences p = c.getSharedPreferences("kindesk", Context.MODE_PRIVATE);
            long now = System.currentTimeMillis();
            long from = Math.max(p.getLong("remindedUpTo", now - 15 * 60_000L), now - 15 * 60_000L);
            long to = now + 60_000L;
            List<Object[]> due = Planner.open(c.getFilesDir()).remindersDue(from, to);
            for (Object[] d : due) notify(c, (Planner.Meeting) d[0], (Long) d[1]);
            p.edit().putLong("remindedUpTo", to).apply();
        }
        schedule(c); // also after the phone restarts
    }

    /** Sets the alarm for the next reminder (or cancels it if there is none). */
    static void schedule(Context context) {
        Context c = context.getApplicationContext();
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 1,
                new Intent(c, ReminderReceiver.class).setAction(ACTION_REMIND),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long at = Planner.open(c.getFilesDir()).nextReminder(System.currentTimeMillis());
        if (at < 0) {
            am.cancel(pi);
            return;
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Math.max(at, System.currentTimeMillis() + 1000), pi);
    }

    private static void notify(Context c, Planner.Meeting m, long start) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Meeting reminders",
                    NotificationManager.IMPORTANCE_HIGH));
        }
        int id = m.id.hashCode();
        PendingIntent startIt = PendingIntent.getActivity(c, id,
                new Intent(c, MeetingActivity.class).putExtra(MeetingActivity.EXTRA_START_CODE, m.code)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent joinIt = PendingIntent.getActivity(c, id + 1,
                new Intent(c, MeetingActivity.class).putExtra(MeetingActivity.EXTRA_JOIN_CODE, m.code)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(c, id + 2,
                new Intent(c, PlannerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long mins = Math.max(0, (start - System.currentTimeMillis() + 30_000L) / 60_000L);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_kindesk_small)
                .setColor(Ui.VIOLET)
                .setContentTitle(m.title)
                .setContentText(mins <= 0 ? "Starting now" : "Starts in " + mins + " min · " + m.minutes + " min long")
                .setContentIntent(open)
                .setAutoCancel(true)
                .addAction(new Notification.Action.Builder(null, "Start (host)", startIt).build())
                .addAction(new Notification.Action.Builder(null, "Join", joinIt).build())
                .build();
        try {
            nm.notify(id, n);
        } catch (SecurityException ignored) {
            // Notifications turned off for Kindesk.
        }
    }
}
