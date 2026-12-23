package app.hairhistory;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.HashSet;
import java.util.Set;

/** A screen that shows the page in assets/index.html, clear of the status bar, buttons and keyboard. */
abstract class WebScreen extends Activity {
    static final String PAGE = "file:///android_asset/index.html";

    protected Store store;
    protected WebView web;
    private LinearLayout root;
    private View top, bottom;
    private long seen; // the version of the saved data this screen knows about

    /** The address to open, which tells the page what it is for. */
    abstract String address();

    abstract Bridge bridge();

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#141118"));
        top = new View(this);
        bottom = new View(this);
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        root.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int t, b;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                t = bars.top;
                b = Math.max(bars.bottom, in.getInsets(WindowInsets.Type.ime()).bottom);
                v.setPadding(bars.left, 0, bars.right, 0);
            } else {
                t = in.getSystemWindowInsetTop();
                b = in.getSystemWindowInsetBottom();
            }
            height(top, t);
            height(bottom, b);
            return Build.VERSION.SDK_INT >= 30 ? WindowInsets.CONSUMED : in.consumeSystemWindowInsets();
        });
        setContentView(root);
        start();
    }

    private static void height(View v, int h) {
        if (v.getLayoutParams().height == h) return;
        v.getLayoutParams().height = h;
        v.requestLayout();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void start() {
        if (isDestroyed()) return;
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#141118"));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setTextZoom(100);
        web.addJavascriptInterface(bridge(), "NH");
        web.setWebViewClient(new WebViewClient() {
            @Override // links open in the phone's browser
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest r) {
                String scheme = r.getUrl().getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()));
                    } catch (ActivityNotFoundException ignored) {
                    }
                    return true;
                }
                return !"file".equals(scheme);
            }

            @Override // if the phone runs short of memory, open the page again instead of crashing
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                root.removeView(view);
                view.destroy();
                start();
                return true;
            }
        });
        chrome(web);
        root.addView(web, 1, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        web.loadUrl(address());
    }

    /** For screens that need to pick files. */
    void chrome(WebView view) {
    }

    void run(String js) {
        if (web != null) web.evaluateJavascript(js, null);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            root.removeView(web);
            web.destroy();
        }
        web = null;
        super.onDestroy();
    }

    /** What the page can ask of the phone, on either screen. The other methods do nothing until a screen overrides them. */
    class Bridge {
        @JavascriptInterface
        public String load() {
            seen = Store.VERSION.get();
            return store.load();
        }

        @JavascriptInterface
        public void save(String s) {
            long before = Store.VERSION.get();
            long now = store.save(s);
            if (seen == before) seen = now;
        }

        @JavascriptInterface // true when another screen has saved since this one looked
        public boolean stale() {
            return seen != Store.VERSION.get();
        }

        @JavascriptInterface
        public void broken() {
            store.broken();
        }

        @JavascriptInterface
        public String photo(String key) {
            return store.photo(key);
        }

        @JavascriptInterface
        public boolean putPhoto(String key, String base64) {
            return store.putPhoto(key, base64);
        }

        @JavascriptInterface
        public void tidy(String keep) {
            Set<String> names = new HashSet<>();
            try {
                JSONArray a = new JSONArray(keep);
                for (int i = 0; i < a.length(); i++) names.add(a.getString(i));
            } catch (JSONException e) {
                return;
            }
            store.tidy(names);
        }

        @JavascriptInterface
        public void schedule(String json) {
            Reminders.schedule(getApplicationContext(), json);
        }

        @JavascriptInterface // done, deleted or switched off, so a waiting snooze must not ring
        public void unsnooze(String id) {
            Reminders.unsnooze(getApplicationContext(), id);
        }

        @JavascriptInterface
        public String version() {
            try {
                android.content.pm.PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0);
                return p.versionName + " (Build " + p.getLongVersionCode() + ")";
            } catch (Exception e) {
                return "";
            }
        }

        /** True when the page should confirm it. Newer phones show their own message. */
        @JavascriptInterface
        public boolean copy(String text) {
            runOnUiThread(() -> ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("Hair History", text)));
            return Build.VERSION.SDK_INT < 33;
        }
    }
}
