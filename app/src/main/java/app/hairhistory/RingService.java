package app.hairhistory;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;

import org.json.JSONException;
import org.json.JSONObject;

/** Rings one reminder for up to a minute, then leaves its notification behind. */
public class RingService extends Service {
    static final String STOP = "stop", SNOOZE = "snooze";
    private static final long RING_FOR = 60000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private String ringing; // the reminder now sounding
    private final Runnable quiet = () -> {
        silence();
        stopForeground(STOP_FOREGROUND_DETACH);
        stopSelf();
    };

    static int noteId(String id) {
        return 1 + (id.hashCode() & 0x7fffff);
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String item = i == null ? null : i.getStringExtra("item");
        if (item == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        JSONObject o;
        try {
            o = new JSONObject(item);
        } catch (JSONException e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String id = o.optString("id"), action = i.getAction();
        if (STOP.equals(action) || SNOOZE.equals(action)) {
            if (SNOOZE.equals(action)) Reminders.snooze(this, item);
            getSystemService(NotificationManager.class).cancel(noteId(id));
            if (ringing == null || ringing.equals(id)) {
                silence();
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        silence();
        if (ringing != null) stopForeground(STOP_FOREGROUND_DETACH); // the earlier one stays as a notification
        ringing = id;
        Notification n = note(o, item);
        if (Build.VERSION.SDK_INT >= 29) startForeground(noteId(id), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(noteId(id), n);
        if (!o.optBoolean("silent")) sound(o.optInt("volume", 80));
        main.removeCallbacks(quiet);
        main.postDelayed(quiet, RING_FOR);
        return START_NOT_STICKY;
    }

    private Notification note(JSONObject o, String item) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("ring", "Reminders", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null); // the service plays the sound, at the volume set in the app
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);
        String id = o.optString("id");
        int code = noteId(id);
        PendingIntent open = PendingIntent.getActivity(this, code,
                AlarmActivity.intent(this, item, false), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent done = PendingIntent.getActivity(this, code,
                AlarmActivity.intent(this, item, true), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent snooze = PendingIntent.getService(this, code,
                new Intent(this, RingService.class).setAction(SNOOZE).setData(Uri.parse("snooze://" + code)).putExtra("item", item),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "ring")
                .setSmallIcon(R.drawable.bell)
                .setContentTitle(o.optString("title"))
                .setContentText(o.optString("note"))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(open)
                .setFullScreenIntent(open, true)
                .addAction(new Notification.Action.Builder(null, "Snooze", snooze).build())
                .addAction(new Notification.Action.Builder(null, "Done", done).build())
                .build();
    }

    private void sound(int volume) {
        float v = Math.max(0, Math.min(100, volume)) / 100f;
        if (v == 0) return;
        AudioAttributes alarm = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        try {
            Uri u = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM);
            if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            player = new MediaPlayer();
            player.setAudioAttributes(alarm);
            player.setDataSource(this, u);
            player.setLooping(true);
            player.setVolume(v, v);
            player.prepare();
            player.start();
        } catch (Exception e) {
            silence();
        }
        Vibrator buzz = getSystemService(Vibrator.class);
        if (buzz != null) buzz.vibrate(VibrationEffect.createWaveform(new long[]{0, 500, 700}, 0), alarm);
    }

    private void silence() {
        if (player != null) {
            player.release();
            player = null;
        }
        Vibrator buzz = getSystemService(Vibrator.class);
        if (buzz != null) buzz.cancel();
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(quiet);
        silence();
        super.onDestroy();
    }
}
