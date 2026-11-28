package ma.epoxymaroc.guardian;

import android.content.Context;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Iterator;

/** Mémoire locale de l'assistant : faits mémorisés + compteur d'utilisation des outils. */
public class Mem {
    private static File file(Context c, String name) { return new File(c.getFilesDir(), name); }

    static JSONObject load(Context c, String name) {
        try {
            File f = file(c, name);
            if (!f.exists()) return new JSONObject();
            byte[] b = new byte[(int) f.length()];
            try (FileInputStream in = new FileInputStream(f)) { in.read(b); }
            return new JSONObject(new String(b, "UTF-8"));
        } catch (Exception e) { return new JSONObject(); }
    }

    static void store(Context c, String name, JSONObject o) {
        try (FileOutputStream out = new FileOutputStream(file(c, name))) {
            out.write(o.toString().getBytes("UTF-8"));
        } catch (Exception ignored) { }
    }

    public static void remember(Context c, String key, String value) {
        JSONObject o = load(c, "memory.json");
        try { o.put(key, value); } catch (Exception ignored) { }
        store(c, "memory.json", o);
    }

    public static boolean forget(Context c, String key) {
        JSONObject o = load(c, "memory.json");
        boolean had = o.has(key);
        o.remove(key);
        store(c, "memory.json", o);
        return had;
    }

    public static void bump(Context c, String tool) {
        JSONObject o = load(c, "usage.json");
        try { o.put(tool, o.optInt(tool, 0) + 1); } catch (Exception ignored) { }
        store(c, "usage.json", o);
    }

    public static String promptText(Context c) {
        StringBuilder sb = new StringBuilder();
        JSONObject m = load(c, "memory.json");
        Iterator<String> it = m.keys();
        while (it.hasNext() && sb.length() < 3000) {
            String k = it.next();
            sb.append("- ").append(k).append(": ").append(m.optString(k)).append("\n");
        }
        if (sb.length() == 0) sb.append("(vide)\n");
        JSONObject u = load(c, "usage.json");
        StringBuilder us = new StringBuilder();
        Iterator<String> it2 = u.keys();
        while (it2.hasNext()) {
            String k = it2.next();
            us.append(k).append("=").append(u.optInt(k)).append(" ");
        }
        if (us.length() > 0) sb.append("Outils les plus utilisés: ").append(us.toString().trim()).append("\n");
        return sb.toString();
    }
}
