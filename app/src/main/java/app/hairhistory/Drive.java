package app.hairhistory;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentSender;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Backup to a folder in the owner's own Google Drive. The permission asked for (drive.file) only reaches
 * files that this Google project made, so the rest of the Drive can't be seen.
 */
final class Drive {
    interface Done {
        void done(String op, boolean ok, String info);
    }

    private static final String SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String API = "https://www.googleapis.com/drive/v3/";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";
    private static final String FOLDER = "Hair History Backups";
    private static final String FOLDER_TYPE = "application/vnd.google-apps.folder";
    private static final int KEEP = 7; // daily backups kept; older ones go to the Drive bin
    private static final Pattern PHOTO = Pattern.compile("\"photo:([a-z0-9]+)\"");
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();

    private final Activity activity;
    private final int code;
    private final Done done;
    private final Store store;
    private String op, data, token;

    volatile String restored = "";

    Drive(Activity a, int requestCode, Done d) {
        activity = a;
        code = requestCode;
        done = d;
        store = new Store(a);
    }

    /** op is "connect", "backup" or "restore". Only connect and restore may put a Google screen up. */
    void start(String what, String given) {
        op = what;
        data = given;
        AuthorizationRequest ask = AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(new Scope(SCOPE))).build();
        Identity.getAuthorizationClient(activity).authorize(ask)
                .addOnSuccessListener(this::answer)
                .addOnFailureListener(e -> fail(reason(e)));
    }

    private void answer(AuthorizationResult r) {
        if (!r.hasResolution()) {
            work(r.getAccessToken());
            return;
        }
        if ("backup".equals(op)) {
            fail("Open Backup & Restore and Connect Again");
            return;
        }
        try {
            activity.startIntentSenderForResult(r.getPendingIntent().getIntentSender(), code, null, 0, 0, 0);
        } catch (IntentSender.SendIntentException e) {
            fail("Couldn’t Open Google Sign-In");
        }
    }

    /** Google's screen has closed. */
    void signedIn(Intent i) {
        try {
            work(Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(i).getAccessToken());
        } catch (ApiException e) {
            fail(reason(e));
        } catch (RuntimeException e) {
            fail("Google Drive Wasn’t Connected");
        }
    }

    private static String reason(Exception e) {
        if (e instanceof ApiException) {
            int s = ((ApiException) e).getStatusCode();
            if (s == 16) return "Google Drive Wasn’t Connected";
            if (s == 7) return "No Internet Connection";
            return "Google Sign-In Failed (Code " + s + ")";
        }
        return "Google Sign-In Failed";
    }

    private void fail(String why) {
        done.done(op, false, why);
    }

    private void work(String accessToken) {
        if (accessToken == null) {
            fail("Google Drive Wasn’t Connected");
            return;
        }
        token = accessToken;
        String what = op, given = data;
        WORK.execute(() -> {
            try {
                String info = "";
                if ("connect".equals(what)) info = connect();
                else if ("backup".equals(what)) backup(given);
                else restore();
                done.done(what, true, info);
            } catch (Failed e) {
                done.done(what, false, e.getMessage());
            } catch (IOException e) {
                done.done(what, false, "Couldn’t Reach Google Drive");
            } catch (JSONException | RuntimeException e) {
                done.done(what, false, "Google Drive Gave an Unexpected Answer");
            }
        });
    }

    private static final class Failed extends IOException {
        Failed(String m) {
            super(m);
        }
    }

    private String connect() throws IOException, JSONException {
        JSONObject me = json("GET", API + "about?fields=user(emailAddress)", null, null);
        String folder = folder(false);
        JSONObject o = new JSONObject();
        o.put("email", me.getJSONObject("user").optString("emailAddress"));
        o.put("has", folder != null && !backups(files(folder)).isEmpty());
        return o.toString();
    }

    private void backup(String state) throws IOException, JSONException {
        String folder = folder(true);
        Map<String, String> there = files(folder);
        for (String key : photosIn(state)) { // photos first, so a backup never points at a missing one
            if (there.containsKey(key + ".jpg")) continue;
            byte[] b = store.photoBytes(key);
            if (b != null) create(folder, key + ".jpg", "image/jpeg", b);
        }
        String name = "backup-" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + ".json";
        byte[] bytes = state.getBytes(StandardCharsets.UTF_8);
        if (there.containsKey(name)) {
            request("PATCH", UPLOAD + "/" + there.get(name) + "?uploadType=media", "application/json", bytes);
        } else {
            create(folder, name, "application/json", bytes);
        }
        List<String> all = backups(files(folder));
        Map<String, String> now = files(folder);
        for (int i = 0; i < all.size() - KEEP; i++) {
            request("PATCH", API + "files/" + now.get(all.get(i)), "application/json",
                    "{\"trashed\":true}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void restore() throws IOException, JSONException {
        String folder = folder(false);
        Map<String, String> there = folder == null ? new LinkedHashMap<>() : files(folder);
        List<String> all = backups(there);
        if (all.isEmpty()) throw new Failed("No Backup in Google Drive Yet");
        String state = new String(request("GET", API + "files/" + there.get(all.get(all.size() - 1)) + "?alt=media", null, null),
                StandardCharsets.UTF_8);
        for (String key : photosIn(state)) {
            if (store.hasPhoto(key) || !there.containsKey(key + ".jpg")) continue;
            if (!store.putPhotoBytes(key, request("GET", API + "files/" + there.get(key + ".jpg") + "?alt=media", null, null))) {
                throw new Failed("Not Enough Room for the Photos");
            }
        }
        restored = state;
    }

    private static Set<String> photosIn(String state) {
        Set<String> keys = new LinkedHashSet<>();
        Matcher m = PHOTO.matcher(state);
        while (m.find()) keys.add(m.group(1));
        return keys;
    }

    private static List<String> backups(Map<String, String> files) {
        List<String> names = new ArrayList<>();
        for (String n : files.keySet()) if (n.matches("backup-\\d{4}-\\d\\d-\\d\\d\\.json")) names.add(n);
        Collections.sort(names);
        return names;
    }

    private static String enc(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8");
    }

    /** The backup folder's id, making it if asked. */
    private String folder(boolean make) throws IOException, JSONException {
        String q = "name='" + FOLDER + "' and mimeType='" + FOLDER_TYPE + "' and trashed=false";
        JSONArray a = json("GET", API + "files?fields=files(id)&q=" + enc(q), null, null).getJSONArray("files");
        if (a.length() > 0) return a.getJSONObject(0).getString("id");
        if (!make) return null;
        JSONObject o = new JSONObject();
        o.put("name", FOLDER);
        o.put("mimeType", FOLDER_TYPE);
        return json("POST", API + "files?fields=id", "application/json", o.toString().getBytes(StandardCharsets.UTF_8)).getString("id");
    }

    /** Name to id, for everything in the folder. */
    private Map<String, String> files(String folder) throws IOException, JSONException {
        Map<String, String> out = new LinkedHashMap<>();
        String page = "";
        do {
            JSONObject r = json("GET", API + "files?pageSize=1000&fields=nextPageToken,files(id,name)&q="
                    + enc("'" + folder + "' in parents and trashed=false") + (page.isEmpty() ? "" : "&pageToken=" + enc(page)), null, null);
            JSONArray a = r.getJSONArray("files");
            for (int i = 0; i < a.length(); i++) out.put(a.getJSONObject(i).getString("name"), a.getJSONObject(i).getString("id"));
            page = r.optString("nextPageToken");
        } while (!page.isEmpty());
        return out;
    }

    private void create(String folder, String name, String type, byte[] bytes) throws IOException, JSONException {
        JSONObject meta = new JSONObject();
        meta.put("name", name);
        meta.put("parents", new JSONArray().put(folder));
        String line = "hairhistory" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + line + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" + meta
                + "\r\n--" + line + "\r\nContent-Type: " + type + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(bytes);
        body.write(("\r\n--" + line + "--").getBytes(StandardCharsets.UTF_8));
        request("POST", UPLOAD + "?uploadType=multipart&fields=id", "multipart/related; boundary=" + line, body.toByteArray());
    }

    private JSONObject json(String method, String url, String type, byte[] body) throws IOException, JSONException {
        return new JSONObject(new String(request(method, url, type, body), StandardCharsets.UTF_8));
    }

    private byte[] request(String method, String url, String type, byte[] body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
            if ("PATCH".equals(method)) { // Java has no PATCH of its own
                c.setRequestMethod("POST");
                c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
            } else {
                c.setRequestMethod(method);
            }
            c.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", type);
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream o = c.getOutputStream()) {
                    o.write(body);
                }
            }
            int status = c.getResponseCode();
            if (status == 403) throw new Failed("Google Drive Said No. Is It Full?");
            if (status >= 300) throw new Failed("Google Drive Error " + status);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}
