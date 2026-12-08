package com.abouhilalbadr.quiethome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// The screensaver's paintings: public-domain works from the Art Institute of Chicago, listed in
// assets/art/paintings.tsv (made by tools/paintings.py) and downloaded from Wikimedia Commons, which
// hosts the museum's public-domain scans. The last MAX_KEPT pictures stay on the TV for when it's offline.
// The painting on screen is remembered, so the home screen can use it as its background.
final class ArtStore {
    static final class Painting {
        final String id, title, artist, date, file;
        Painting(String[] f) { id = f[0]; title = f[1]; artist = f[2]; date = f[3]; file = f[4]; }
        String byline() { return artist.isEmpty() ? date : date.isEmpty() ? artist : artist + " · " + date; }
    }

    private static final String PREFS = "art";
    private static final int MAX_KEPT = 40;
    private static final String AGENT = "QuietHome/1.0 (https://github.com/abouhilalbadr/quiet-home)";

    static List<Painting> list(Context c) {
        List<Painting> out = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                c.getAssets().open("art/paintings.tsv"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("#")) continue;
                String[] f = line.split("\t", -1);
                if (f.length >= 5 && !f[4].isEmpty()) out.add(new Painting(f));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "art");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static File file(Context c, Painting p) { return new File(dir(c), p.id + ".jpg"); }

    // The ids on the list. A painting taken off the list in an update is no longer shown, even if the TV
    // still has its picture.
    private static Set<String> ids;
    private static synchronized Set<String> ids(Context c) {
        if (ids == null) {
            ids = new HashSet<>();
            for (Painting p : list(c)) ids.add(p.id);
        }
        return ids;
    }

    // Paintings already on the TV, to show when there's no internet.
    static List<Painting> kept(Context c, List<Painting> all) {
        List<Painting> out = new ArrayList<>();
        for (Painting p : all) if (file(c, p).isFile()) out.add(p);
        return out;
    }

    // Downloads a painting about `width` pixels wide (a size Wikimedia already keeps). Blocking: call it
    // off the main thread. Returns the file, or null when the download fails.
    static File download(Context c, Painting p, int width) {
        File target = file(c, p);
        if (target.isFile()) return target;
        File part = new File(target.getPath() + ".part");
        HttpURLConnection conn = null;
        try {
            String name = URLEncoder.encode(p.file, "UTF-8").replace("+", "%20");
            URL url = new URL("https://commons.wikimedia.org/wiki/Special:FilePath/" + name + "?width=" + width);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("User-Agent", AGENT);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true); // to upload.wikimedia.org, still https
            if (conn.getResponseCode() != 200) return null;
            try (InputStream in = conn.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            if (!part.renameTo(target)) return null;
            trim(c);
            return target;
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
            part.delete();
        }
    }

    // Deletes pictures no longer on the list, then keeps the newest MAX_KEPT. The one on screen is never
    // the oldest, so it stays.
    static void trim(Context c) {
        Set<String> listed = ids(c);
        File[] all = dir(c).listFiles((d, n) -> n.endsWith(".jpg"));
        if (all == null) return;
        List<File> kept = new ArrayList<>();
        for (File f : all) {
            if (listed.contains(f.getName().substring(0, f.getName().length() - 4))) kept.add(f);
            else f.delete();
        }
        File[] files = kept.toArray(new File[0]);
        if (files.length <= MAX_KEPT) return;
        Arrays.sort(files, new Comparator<File>() { // not comparingLong: that needs Android 7
            @Override public int compare(File a, File b) { return Long.compare(a.lastModified(), b.lastModified()); }
        });
        for (int i = 0; i < files.length - MAX_KEPT; i++) files[i].delete();
    }

    // Decodes at about the screen's size, in 16-bit colour, so a 1 GB TV has room for two at once.
    static Bitmap decode(File f, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    static void setCurrent(Context c, Painting p) {
        file(c, p).setLastModified(System.currentTimeMillis()); // newest, so trim() keeps it
        prefs(c).edit().putString("current", p.id).apply();
    }

    // The painting the screensaver showed last, if its picture is still on the TV.
    // If that painting was taken off the list, the newest picture still on it.
    static File currentFile(Context c) {
        Set<String> listed = ids(c);
        String id = prefs(c).getString("current", null);
        if (id != null && listed.contains(id)) {
            File f = new File(dir(c), id + ".jpg");
            if (f.isFile()) return f;
        }
        File newest = null;
        File[] all = dir(c).listFiles((d, n) -> n.endsWith(".jpg"));
        if (all != null) for (File f : all) {
            if (!listed.contains(f.getName().substring(0, f.getName().length() - 4))) continue;
            if (newest == null || f.lastModified() > newest.lastModified()) newest = f;
        }
        return newest;
    }

    // The screensaver notes when a button ended it, so the home screen can fade in from the painting.
    static void markWoke(Context c) {
        prefs(c).edit().putLong("woke", System.currentTimeMillis()).apply();
    }

    // True within a few seconds of a button ending the screensaver.
    static boolean justWoke(Context c) {
        long woke = prefs(c).getLong("woke", 0);
        return woke != 0 && System.currentTimeMillis() - woke < 5000;
    }

    // Like justWoke, but true only once.
    static boolean takeJustWoke(Context c) {
        boolean woke = justWoke(c);
        prefs(c).edit().remove("woke").apply();
        return woke;
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, 0); }

    private ArtStore() {}
}
