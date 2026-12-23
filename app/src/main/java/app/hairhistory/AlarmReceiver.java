package app.hairhistory;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONException;
import org.json.JSONObject;

/** A planned time has arrived, or the phone has restarted. */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String item = i.getStringExtra("item");
        if (item == null) {
            Reminders.again(c);
            return;
        }
        try {
            JSONObject o = new JSONObject(item);
            int pre = o.optInt("pre");
            if (pre == 0) {
                c.startForegroundService(new Intent(c, RingService.class).putExtra("item", item));
                return;
            }
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("soon", "Coming Up", NotificationManager.IMPORTANCE_DEFAULT));
            String when = pre >= 1440 ? "Tomorrow" : "In " + pre + " Minutes";
            nm.notify(("soon" + o.optString("id")).hashCode(), new Notification.Builder(c, "soon")
                    .setSmallIcon(R.drawable.bell)
                    .setContentTitle(o.optString("title"))
                    .setContentText(when)
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                    .build());
        } catch (JSONException ignored) {
        }
    }
}
