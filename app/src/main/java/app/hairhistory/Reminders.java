package app.hairhistory;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Sets the phone's alarms from the list the page works out. */
final class Reminders {
    private static final int SNOOZED = 10000;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("alarms", Context.MODE_PRIVATE);
    }

    private static JSONArray list(Context c, String key) {
        try {
            return new JSONArray(prefs(c).getString(key, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static PendingIntent ring(Context c, int code, String item) {
        Intent i = new Intent(c, AlarmReceiver.class).setData(Uri.parse("ring://" + code));
        if (item != null) i.putExtra("item", item);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void set(Context c, int code, JSONObject item) {
        long at = item.optLong("at");
        if (at <= System.currentTimeMillis()) return;
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent p = ring(c, code, item.toString());
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            PendingIntent show = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), p);
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
        }
    }

    private static void cancel(Context c, int code) {
        c.getSystemService(AlarmManager.class).cancel(ring(c, code, null));
    }

    /** Replaces every planned ring with the new list. Snoozes stay, unless their reminder has gone. */
    static synchronized void schedule(Context c, String json) {
        JSONArray next;
        try {
            next = new JSONArray(json);
        } catch (JSONException e) {
            return;
        }
        JSONArray before = list(c, "list");
        for (int i = 0; i < before.length(); i++) cancel(c, i);
        for (int i = 0; i < next.length(); i++) {
            JSONObject o = next.optJSONObject(i);
            if (o != null) set(c, i, o);
        }
        prefs(c).edit().putString("list", next.toString()).apply();
    }

    private static int snoozeCode(String id) {
        return SNOOZED + (id.hashCode() & 0xfffff);
    }

    static synchronized void snooze(Context c, String item) {
        try {
            JSONObject o = new JSONObject(item);
            o.put("at", System.currentTimeMillis() + Math.max(1, o.optInt("snooze", 5)) * 60000L);
            o.put("pre", 0);
            set(c, snoozeCode(o.optString("id")), o);
            JSONArray keep = without(c, o.optString("id"));
            keep.put(o);
            prefs(c).edit().putString("snoozed", keep.toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    /** The snooze list without this reminder and without anything already past. */
    private static JSONArray without(Context c, String id) {
        JSONArray all = list(c, "snoozed"), keep = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            if (o != null && !o.optString("id").equals(id) && o.optLong("at") > System.currentTimeMillis()) keep.put(o);
        }
        return keep;
    }

    static synchronized void unsnooze(Context c, String id) {
        cancel(c, snoozeCode(id));
        prefs(c).edit().putString("snoozed", without(c, id).toString()).apply();
    }

    /** After a restart or an update, when the phone has forgotten its alarms. */
    static synchronized void again(Context c) {
        JSONArray a = list(c, "list");
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) set(c, i, o);
        }
        JSONArray s = list(c, "snoozed");
        for (int i = 0; i < s.length(); i++) {
            JSONObject o = s.optJSONObject(i);
            if (o != null) set(c, snoozeCode(o.optString("id")), o);
        }
    }
}
