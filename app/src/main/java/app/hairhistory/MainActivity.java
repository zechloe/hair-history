package app.hairhistory;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;

import org.json.JSONException;
import org.json.JSONObject;

/** The app. */
public class MainActivity extends WebScreen {
    static final String FINISH = "finish"; // a reminder to finish off inside the app
    private static final int PICK = 1, NOTIFY = 2, SIGN_IN = 3;

    private ValueCallback<Uri[]> picking;
    private String pending = "";
    private Drive drive;

    @Override
    protected void onCreate(Bundle saved) {
        takePending(getIntent());
        drive = new Drive(this, SIGN_IN, (op, ok, info) -> runOnUiThread(() ->
                run("window.onDrive&&onDrive(" + JSONObject.quote(op) + "," + ok + "," + JSONObject.quote(info) + ")")));
        super.onCreate(saved);
    }

    @Override
    String address() {
        return PAGE;
    }

    @Override
    Bridge bridge() {
        return new Phone();
    }

    private void takePending(Intent i) {
        String id = i == null ? null : i.getStringExtra(FINISH);
        if (id != null) {
            pending = id;
            i.removeExtra(FINISH);
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        takePending(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        run("window.onResume&&onResume()");
    }

    @Override
    void chrome(WebView view) {
        view.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> done, FileChooserParams params) {
                if (picking != null) picking.onReceiveValue(null);
                picking = done;
                boolean backup = String.join(",", params.getAcceptTypes()).contains("json");
                Intent i;
                if (backup) {
                    i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                } else if (Build.VERSION.SDK_INT >= 33) {
                    i = new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
                    if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, Math.min(6, MediaStore.getPickImagesMaxLimit()));
                    }
                } else {
                    i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
                            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                }
                try {
                    startActivityForResult(i, PICK);
                } catch (ActivityNotFoundException e) {
                    picking = null;
                    return false;
                }
                return true;
            }
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent i) {
        super.onActivityResult(request, result, i);
        if (request == SIGN_IN) {
            drive.signedIn(i);
            return;
        }
        if (request != PICK || picking == null) return;
        Uri[] list = null;
        if (result == RESULT_OK && i != null) {
            ClipData c = i.getClipData();
            if (c != null) {
                list = new Uri[c.getItemCount()];
                for (int n = 0; n < list.length; n++) list[n] = c.getItemAt(n).getUri();
            } else if (i.getData() != null) {
                list = new Uri[]{i.getData()};
            }
        }
        picking.onReceiveValue(list);
        picking = null;
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        super.onRequestPermissionsResult(request, names, results);
        run("window.onResume&&onResume()");
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web == null) {
            moveTaskToBack(true);
            return;
        }
        web.evaluateJavascript("window.onBack?onBack():'exit'", r -> {
            if (r != null && r.contains("exit")) moveTaskToBack(true);
        });
    }

    private void settings(String action, boolean forThisApp) {
        Intent i = new Intent(action);
        if (forThisApp) i.setData(Uri.parse("package:" + getPackageName()));
        else i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    private class Phone extends Bridge {
        @JavascriptInterface
        public String perms() {
            NotificationManager nm = getSystemService(NotificationManager.class);
            JSONObject o = new JSONObject();
            try {
                o.put("note", nm.areNotificationsEnabled());
                o.put("alarm", Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager.class).canScheduleExactAlarms());
                o.put("full", Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent());
                o.put("batt", getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()));
            } catch (JSONException ignored) {
            }
            return o.toString();
        }

        @JavascriptInterface
        public void allow(String which) {
            runOnUiThread(() -> {
                if ("note".equals(which)) {
                    SharedPreferences p = getSharedPreferences("local", MODE_PRIVATE);
                    if (Build.VERSION.SDK_INT >= 33 && !p.getBoolean("askedNotify", false)
                            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        p.edit().putBoolean("askedNotify", true).apply();
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
                    } else {
                        settings(Settings.ACTION_APP_NOTIFICATION_SETTINGS, false);
                    }
                } else if ("alarm".equals(which) && Build.VERSION.SDK_INT >= 31) {
                    settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, true);
                } else if ("full".equals(which) && Build.VERSION.SDK_INT >= 34) {
                    settings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, true);
                } else if ("batt".equals(which)) {
                    settings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true);
                }
            });
        }

        @JavascriptInterface
        public String pending() {
            String id = pending;
            pending = "";
            return id;
        }

        @JavascriptInterface
        public void drive(String op, String data) {
            runOnUiThread(() -> drive.start(op, data));
        }

        @JavascriptInterface
        public String driveData() {
            return drive.restored;
        }
    }
}
