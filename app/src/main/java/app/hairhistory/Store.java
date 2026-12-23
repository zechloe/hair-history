package app.hairhistory;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Base64;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/** The saved data: one state file and a folder of photos, both inside the app. */
final class Store {
    /** Goes up with every save, so a screen can tell that another one has saved since it last looked. */
    static final AtomicLong VERSION = new AtomicLong();
    private final File data, photos;
    private final AtomicFile state;
    private final File old;

    Store(Context c) {
        data = new File(c.getFilesDir(), "data");
        photos = new File(data, "photos");
        photos.mkdirs();
        state = new AtomicFile(new File(data, "state.json"));
        old = c.getFilesDir();
    }

    String load() {
        synchronized (VERSION) {
            try {
                return new String(state.readFully(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                return null;
            }
        }
    }

    /** Returns the version of this save. */
    long save(String s) {
        synchronized (VERSION) {
            FileOutputStream o = null;
            try {
                o = state.startWrite();
                o.write(s.getBytes(StandardCharsets.UTF_8));
                state.finishWrite(o);
            } catch (IOException e) {
                if (o != null) state.failWrite(o);
            }
            return VERSION.incrementAndGet();
        }
    }

    /** The saved file could not be read. Keep it, so nothing is lost. */
    void broken() {
        state.getBaseFile().renameTo(new File(old, "state-" + System.currentTimeMillis() + ".json"));
    }

    private File file(String key) {
        return new File(photos, key.replaceAll("[^a-z0-9]", "") + ".jpg");
    }

    boolean hasPhoto(String key) {
        return file(key).exists();
    }

    byte[] photoBytes(String key) {
        try {
            return new AtomicFile(file(key)).readFully();
        } catch (IOException e) {
            return null;
        }
    }

    String photo(String key) {
        byte[] b = photoBytes(key);
        return b == null ? "" : Base64.encodeToString(b, Base64.NO_WRAP);
    }

    boolean putPhotoBytes(String key, byte[] bytes) {
        AtomicFile f = new AtomicFile(file(key));
        FileOutputStream o = null;
        try {
            o = f.startWrite();
            o.write(bytes);
            f.finishWrite(o);
            return true;
        } catch (IOException e) {
            if (o != null) f.failWrite(o);
            return false;
        }
    }

    boolean putPhoto(String key, String base64) {
        try {
            return putPhotoBytes(key, Base64.decode(base64, Base64.DEFAULT));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Removes photo files that nothing uses any more. */
    void tidy(Set<String> keep) {
        File[] all = photos.listFiles();
        if (all == null) return;
        for (File f : all) {
            String n = f.getName();
            if (n.endsWith(".jpg") && !keep.contains(n.substring(0, n.length() - 4))) f.delete();
        }
    }
}
