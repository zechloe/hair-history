package app.hairhistory;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;

import org.json.JSONException;
import org.json.JSONObject;

/** The full-screen reminder, over the lock screen if need be. */
public class AlarmActivity extends WebScreen {
    private static final String ITEM = "item", DONE = "done";

    static Intent intent(Context c, String item, boolean done) {
        return new Intent(c, AlarmActivity.class)
                .setData(Uri.parse("alarm://" + RingService.noteId(id(item)) + (done ? "/done" : "")))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(ITEM, item)
                .putExtra(DONE, done);
    }

    private static String id(String item) {
        try {
            return new JSONObject(item).optString("id");
        } catch (JSONException e) {
            return "";
        }
    }

    private String item = "{}";

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle saved) {
        String given = getIntent().getStringExtra(ITEM);
        if (given != null) item = given;
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        super.onCreate(saved);
    }

    @Override
    String address() {
        String kind = getIntent().getBooleanExtra(DONE, false) ? "done" : "alarm";
        return PAGE + "#" + kind + "=" + id(item).replaceAll("[^a-z0-9]", "");
    }

    @Override
    Bridge bridge() {
        return new Alarm();
    }

    /** Stops the sound, clears the notification and leaves. */
    private void finishRing() {
        startService(new Intent(this, RingService.class).setAction(RingService.STOP).putExtra("item", item));
        finishAndRemoveTask();
    }

    private class Alarm extends Bridge {
        @JavascriptInterface
        public void snooze(String id) {
            runOnUiThread(() -> {
                Reminders.snooze(getApplicationContext(), item);
                finishRing();
            });
        }

        @JavascriptInterface
        public void close() {
            runOnUiThread(() -> {
                Reminders.unsnooze(getApplicationContext(), id(item));
                finishRing();
            });
        }

        /** Haircut and measuring reminders are finished inside the app, where the details are entered. */
        @JavascriptInterface
        public void openToFinish(String id) {
            runOnUiThread(() -> {
                KeyguardManager k = getSystemService(KeyguardManager.class);
                if (k.isKeyguardLocked()) k.requestDismissKeyguard(AlarmActivity.this, null);
                startActivity(new Intent(AlarmActivity.this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(MainActivity.FINISH, id));
                Reminders.unsnooze(getApplicationContext(), id);
                finishRing();
            });
        }
    }
}
