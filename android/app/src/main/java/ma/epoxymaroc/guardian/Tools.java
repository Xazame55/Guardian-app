package ma.epoxymaroc.guardian;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.telephony.SmsManager;
import android.webkit.MimeTypeMap;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Les outils que l'assistant peut appeler. Les actions sensibles demandent toujours une confirmation. */
public class Tools {
    public interface Confirmer { boolean confirm(String message); }

    private final Context ctx;
    private final Confirmer cf;
    private List<List<File>> lastDups = new ArrayList<>();

    public Tools(Context c, Confirmer cf) { this.ctx = c.getApplicationContext(); this.cf = cf; }

    public String run(String tool, JSONObject a) {
        try {
            Mem.bump(ctx, tool);
            switch (tool) {
                case "get_time": return new SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date());
                case "phone_info": return phoneInfo();
                case "open_app": return openApp(a.optString("name"));
                case "open_url": return openUrl(a.optString("url"));
                case "open_file": return openFile(a.optString("path"));
                case "list_files": return listFiles(a.optString("dir", ""));
                case "search_files": return searchFiles(a.optString("query"), a.optString("dir", ""));
                case "find_duplicates": return findDuplicates(a.optString("dir", ""));
                case "trash_duplicates": return trashDuplicates(a.optString("keep", "newest"));
                case "trash_files": return trashFiles(a.optJSONArray("paths"));
                case "list_trash": return listTrash();
                case "restore_trash": return restoreTrash(a.optString("match", "all"));
                case "empty_trash": return emptyTrash();
                case "organize_files": return organize(a.optString("dir", "Download"), a.optBoolean("dry_run", true));
                case "undo_organize": return undoOrganize();
                case "scan_files": return scanFiles(a.optString("dir", "Download"));
                case "scan_installed_apps": return scanInstalledApps();
                case "security_audit": return securityAudit();
                case "find_contact": return findContact(a.optString("name"));
                case "send_sms": return sendSms(a.optString("number"), a.optString("text"));
                case "whatsapp_message": return whatsapp(a.optString("number"), a.optString("text"), a.optBoolean("auto_send", false));
                case "dial": return dial(a.optString("number"));
                case "ui_read_screen": return needSvc() ? "ERROR: خدمة إمكانية الوصول غير مفعلة (الإعدادات)" : GuardianService.inst.dump();
                case "ui_click": return uiClick(a.optString("text"));
                case "ui_type": return needSvc() ? "ERROR: خدمة إمكانية الوصول غير مفعلة" : GuardianService.inst.typeText(a.optString("text"));
                case "ui_global": return needSvc() ? "ERROR: خدمة إمكانية الوصول غير مفعلة" : String.valueOf(GuardianService.inst.global(a.optString("action")));
                case "ui_scroll": return needSvc() ? "ERROR: خدمة إمكانية الوصول غير مفعلة" : String.valueOf(GuardianService.inst.scroll(!"backward".equals(a.optString("direction"))));
                case "remember": Mem.remember(ctx, a.optString("key"), a.optString("value")); return "OK";
                case "forget": return Mem.forget(ctx, a.optString("key")) ? "OK" : "clé introuvable";
                default: return "ERROR: outil inconnu " + tool;
            }
        } catch (SecurityException e) {
            return "ERROR: صلاحية ناقصة: " + e.getMessage();
        } catch (Exception e) {
            return "ERROR: " + e;
        }
    }

    // ---------- utilitaires ----------
    private boolean needSvc() { return GuardianService.inst == null; }

    private File root() { return Environment.getExternalStorageDirectory(); }

    private File resolve(String p) {
        if (p == null || p.isEmpty()) return root();
        return p.startsWith("/") ? new File(p) : new File(root(), p);
    }

    private boolean underStorage(File f) {
        try { return f.getCanonicalPath().startsWith(root().getCanonicalPath()); } catch (Exception e) { return false; }
    }

    private String rel(File f) {
        String r = root().getAbsolutePath();
        String p = f.getAbsolutePath();
        return p.startsWith(r) ? p.substring(r.length()) : p;
    }

    private static String human(long b) {
        if (b < 1024) return b + " B";
        if (b < 1048576) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1073741824L) return String.format(Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(Locale.US, "%.2f GB", b / 1073741824.0);
    }

    private static String ext(File f) {
        String n = f.getName();
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    private File trashDir() { return new File(root(), "Guardian_Trash"); }

    private void walk(File dir, List<File> out, int cap) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (out.size() >= cap) return;
            if (f.isDirectory()) {
                String n = f.getName();
                if (n.equals("Guardian_Trash")) continue;
                if (f.getAbsolutePath().endsWith("/Android/data") || f.getAbsolutePath().endsWith("/Android/obb")) continue;
                walk(f, out, cap);
            } else out.add(f);
        }
    }

    private static String sha256(File f, long limit) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
                total += n;
                if (limit > 0 && total >= limit) break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private boolean moveFile(File from, File to) {
        to.getParentFile().mkdirs();
        if (from.renameTo(to)) return true;
        try (InputStream in = new FileInputStream(from);
             java.io.OutputStream out = new java.io.FileOutputStream(to)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception e) { return false; }
        return from.delete();
    }

    private File uniqueTarget(File dir, String name) {
        File t = new File(dir, name);
        int i = 1;
        String base = name, ex = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) { base = name.substring(0, dot); ex = name.substring(dot); }
        while (t.exists()) t = new File(dir, base + " (" + (i++) + ")" + ex);
        return t;
    }

    // ---------- téléphone ----------
    private String phoneInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("Modèle: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Noyau (lecture seule): ").append(System.getProperty("os.version")).append("\n");
        sb.append("Patch sécurité: ").append(Build.VERSION.SECURITY_PATCH).append("\n");
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        sb.append("RAM: ").append(human(mi.availMem)).append(" libre / ").append(human(mi.totalMem)).append("\n");
        StatFs st = new StatFs(Environment.getDataDirectory().getPath());
        sb.append("Stockage: ").append(human(st.getAvailableBytes())).append(" libre / ").append(human(st.getTotalBytes())).append("\n");
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            sb.append("Batterie: ").append(lvl * 100 / Math.max(scale, 1)).append("%\n");
        }
        return sb.toString();
    }

    private String openApp(String name) {
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> l = pm.queryIntentActivities(main, 0);
        String lo = name.toLowerCase(Locale.ROOT);
        ResolveInfo best = null;
        for (ResolveInfo r : l) {
            String label = r.loadLabel(pm).toString().toLowerCase(Locale.ROOT);
            if (r.activityInfo.packageName.equalsIgnoreCase(name) || label.equals(lo)) { best = r; break; }
            if (best == null && label.contains(lo)) best = r;
        }
        if (best == null) return "ERROR: تطبيق غير موجود: " + name;
        Intent i = pm.getLaunchIntentForPackage(best.activityInfo.packageName);
        if (i == null) return "ERROR: لا يمكن فتحه";
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
        return "OK: فُتح " + best.loadLabel(pm);
    }

    private String openUrl(String url) {
        Uri u = Uri.parse(url);
        String s = u.getScheme() == null ? "" : u.getScheme();
        if (!(s.equals("http") || s.equals("https") || s.equals("mailto") || s.equals("geo")))
            return "ERROR: نوع الرابط غير مسموح";
        ctx.startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return "OK";
    }

    private String openFile(String path) {
        File f = resolve(path);
        if (!f.isFile()) return "ERROR: ملف غير موجود";
        if (ext(f).equals("apk") && !cf.confirm("فتح ملف APK للتثبيت؟\n" + rel(f))) return "ANNULÉ par l'utilisateur";
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(f));
        if (mime == null) mime = "*/*";
        Uri uri = FileProvider.getUriForFile(ctx, "ma.epoxymaroc.guardian.fileprovider", f);
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
        return "OK";
    }

    // ---------- fichiers ----------
    private String listFiles(String dir) {
        File d = resolve(dir);
        File[] fs = d.listFiles();
        if (fs == null) return "ERROR: لا يمكن قراءة المجلد (صلاحية الوصول لكل الملفات؟): " + rel(d);
        Arrays.sort(fs);
        StringBuilder sb = new StringBuilder(rel(d)).append(" — ").append(fs.length).append(" éléments\n");
        int n = 0;
        for (File f : fs) {
            if (n++ >= 100) { sb.append("...\n"); break; }
            sb.append(f.isDirectory() ? "[dir] " : "").append(f.getName());
            if (f.isFile()) sb.append(" (").append(human(f.length())).append(")");
            sb.append("\n");
        }
        return sb.toString();
    }

    private String searchFiles(String q, String dir) {
        List<File> all = new ArrayList<>();
        walk(resolve(dir), all, 60000);
        String lo = q.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (File f : all) {
            if (f.getName().toLowerCase(Locale.ROOT).contains(lo)) {
                sb.append(rel(f)).append(" (").append(human(f.length())).append(")\n");
                if (++n >= 50) break;
            }
        }
        return n == 0 ? "aucun résultat" : sb.toString();
    }

    private String findDuplicates(String dir) throws Exception {
        List<File> all = new ArrayList<>();
        walk(resolve(dir), all, 60000);
        Map<Long, List<File>> bySize = new HashMap<>();
        for (File f : all) if (f.length() > 0) bySize.computeIfAbsent(f.length(), k -> new ArrayList<>()).add(f);
        List<List<File>> groups = new ArrayList<>();
        for (List<File> g : bySize.values()) {
            if (g.size() < 2) continue;
            Map<String, List<File>> quick = new HashMap<>();
            for (File f : g) quick.computeIfAbsent(sha256(f, 65536), k -> new ArrayList<>()).add(f);
            for (List<File> q : quick.values()) {
                if (q.size() < 2) continue;
                Map<String, List<File>> full = new HashMap<>();
                for (File f : q) full.computeIfAbsent(sha256(f, 0), k -> new ArrayList<>()).add(f);
                for (List<File> fl : full.values()) if (fl.size() > 1) groups.add(fl);
            }
        }
        lastDups = groups;
        long wasted = 0;
        for (List<File> g : groups) wasted += g.get(0).length() * (g.size() - 1);
        StringBuilder sb = new StringBuilder();
        sb.append(all.size()).append(" fichiers analysés, ").append(groups.size()).append(" groupes de doublons, espace récupérable: ").append(human(wasted)).append("\n");
        int n = 0;
        for (List<File> g : groups) {
            if (n++ >= 15) { sb.append("...\n"); break; }
            sb.append("• ").append(human(g.get(0).length())).append(": ");
            for (File f : g) sb.append(rel(f)).append(" | ");
            sb.append("\n");
        }
        if (!groups.isEmpty()) sb.append("استعمل trash_duplicates للحذف (إلى سلة قابلة للاسترجاع).");
        return sb.toString();
    }

    private String trashDuplicates(String keep) {
        if (lastDups.isEmpty()) return "ERROR: شغّل find_duplicates أولاً";
        List<File> victims = new ArrayList<>();
        long size = 0;
        for (List<File> g : lastDups) {
            File k = g.get(0);
            for (File f : g) {
                boolean better = keep.equals("oldest") ? f.lastModified() < k.lastModified() : f.lastModified() > k.lastModified();
                if (better) k = f;
            }
            for (File f : g) if (!f.equals(k)) { victims.add(f); size += f.length(); }
        }
        if (!cf.confirm("نقل " + victims.size() + " ملف مكرر (" + human(size) + ") إلى سلة Guardian_Trash؟ يمكن استرجاعها.")) return "ANNULÉ par l'utilisateur";
        int ok = 0;
        for (File f : victims) if (underStorage(f) && toTrash(f)) ok++;
        lastDups = new ArrayList<>();
        return "OK: " + ok + " fichiers déplacés vers la corbeille";
    }

    private boolean toTrash(File f) {
        File t = uniqueTarget(trashDir(), System.currentTimeMillis() + "_" + f.getName());
        if (!moveFile(f, t)) return false;
        JSONObject j = Mem.load(ctx, "trash.json");
        try { j.put(t.getName(), f.getAbsolutePath()); } catch (Exception ignored) { }
        Mem.store(ctx, "trash.json", j);
        return true;
    }

    private String trashFiles(JSONArray paths) {
        if (paths == null || paths.length() == 0) return "ERROR: paths vide";
        List<File> fs = new ArrayList<>();
        long size = 0;
        for (int i = 0; i < paths.length(); i++) {
            File f = resolve(paths.optString(i));
            if (f.isFile() && underStorage(f)) { fs.add(f); size += f.length(); }
        }
        if (fs.isEmpty()) return "ERROR: aucun fichier valide";
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < Math.min(fs.size(), 8); i++) names.append("\n- ").append(fs.get(i).getName());
        if (!cf.confirm("نقل " + fs.size() + " ملف (" + human(size) + ") إلى السلة؟" + names)) return "ANNULÉ par l'utilisateur";
        int ok = 0;
        for (File f : fs) if (toTrash(f)) ok++;
        return "OK: " + ok + " fichiers dans la corbeille";
    }

    private String listTrash() {
        File[] fs = trashDir().listFiles();
        if (fs == null || fs.length == 0) return "السلة فارغة";
        StringBuilder sb = new StringBuilder();
        for (File f : fs) sb.append(f.getName()).append(" (").append(human(f.length())).append(")\n");
        return sb.toString();
    }

    private String restoreTrash(String match) {
        JSONObject j = Mem.load(ctx, "trash.json");
        File[] fs = trashDir().listFiles();
        if (fs == null) return "السلة فارغة";
        int ok = 0;
        for (File f : fs) {
            if (!match.equals("all") && !f.getName().toLowerCase(Locale.ROOT).contains(match.toLowerCase(Locale.ROOT))) continue;
            String orig = j.optString(f.getName(), "");
            File dest = orig.isEmpty() ? new File(root(), "Download/" + f.getName()) : new File(orig);
            File target = uniqueTarget(dest.getParentFile(), dest.getName());
            if (moveFile(f, target)) { ok++; j.remove(f.getName()); }
        }
        Mem.store(ctx, "trash.json", j);
        return "OK: " + ok + " fichiers restaurés";
    }

    private String emptyTrash() {
        File[] fs = trashDir().listFiles();
        if (fs == null || fs.length == 0) return "السلة فارغة";
        long size = 0;
        for (File f : fs) size += f.length();
        if (!cf.confirm("حذف نهائي لـ " + fs.length + " ملف (" + human(size) + ") من السلة؟ لا يمكن التراجع.")) return "ANNULÉ par l'utilisateur";
        for (File f : fs) f.delete();
        Mem.store(ctx, "trash.json", new JSONObject());
        return "OK: corbeille vidée";
    }

    private String category(File f) {
        String e = ext(f);
        Set<String> img = new HashSet<>(Arrays.asList("jpg", "jpeg", "png", "gif", "webp", "heic", "bmp", "svg"));
        Set<String> vid = new HashSet<>(Arrays.asList("mp4", "mkv", "avi", "mov", "3gp", "webm"));
        Set<String> aud = new HashSet<>(Arrays.asList("mp3", "m4a", "wav", "flac", "ogg", "aac", "opus"));
        Set<String> doc = new HashSet<>(Arrays.asList("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "odt", "rtf"));
        Set<String> arc = new HashSet<>(Arrays.asList("zip", "rar", "7z", "tar", "gz"));
        if (img.contains(e)) return "Images";
        if (vid.contains(e)) return "Videos";
        if (aud.contains(e)) return "Audio";
        if (doc.contains(e)) return "Documents";
        if (arc.contains(e)) return "Archives";
        if (e.equals("apk")) return "APKs";
        return "Autres";
    }

    private String organize(String dir, boolean dry) throws Exception {
        File d = resolve(dir);
        File[] fs = d.listFiles();
        if (fs == null) return "ERROR: لا يمكن قراءة المجلد";
        Map<String, Integer> counts = new HashMap<>();
        List<File[]> plan = new ArrayList<>();
        for (File f : fs) {
            if (!f.isFile() || f.getName().startsWith(".")) continue;
            String cat = category(f);
            counts.put(cat, counts.getOrDefault(cat, 0) + 1);
            plan.add(new File[]{f, new File(new File(d, cat), f.getName())});
        }
        if (plan.isEmpty()) return "لا توجد ملفات للترتيب";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : counts.entrySet()) sb.append(e.getKey()).append(": ").append(e.getValue()).append("\n");
        if (dry) return "خطة (بدون تنفيذ) لـ " + rel(d) + ":\n" + sb + "استعمل dry_run=false للتنفيذ.";
        if (!cf.confirm("ترتيب " + plan.size() + " ملف داخل " + rel(d) + " إلى مجلدات حسب النوع؟ يمكن التراجع.")) return "ANNULÉ par l'utilisateur";
        JSONArray journal = new JSONArray();
        int ok = 0;
        for (File[] p : plan) {
            File t = uniqueTarget(p[1].getParentFile() == null ? d : p[1].getParentFile(), p[1].getName());
            if (moveFile(p[0], t)) { ok++; journal.put(new JSONArray().put(p[0].getAbsolutePath()).put(t.getAbsolutePath())); }
        }
        Mem.store(ctx, "organize.json", new JSONObject().put("moves", journal));
        return "OK: " + ok + " fichiers triés\n" + sb;
    }

    private String undoOrganize() {
        JSONObject j = Mem.load(ctx, "organize.json");
        JSONArray moves = j.optJSONArray("moves");
        if (moves == null || moves.length() == 0) return "لا يوجد ترتيب سابق للتراجع عنه";
        int ok = 0;
        for (int i = moves.length() - 1; i >= 0; i--) {
            JSONArray m = moves.optJSONArray(i);
            if (m == null) continue;
            File from = new File(m.optString(1)), to = new File(m.optString(0));
            if (from.exists() && !to.exists() && moveFile(from, to)) ok++;
        }
        Mem.store(ctx, "organize.json", new JSONObject());
        return "OK: " + ok + " fichiers remis à leur place";
    }

    // ---------- sécurité ----------
    private static final Set<String> DANGEROUS = new HashSet<>(Arrays.asList(
        "android.permission.RECEIVE_SMS", "android.permission.SEND_SMS", "android.permission.READ_SMS",
        "android.permission.BIND_ACCESSIBILITY_SERVICE", "android.permission.BIND_DEVICE_ADMIN",
        "android.permission.SYSTEM_ALERT_WINDOW", "android.permission.REQUEST_INSTALL_PACKAGES",
        "android.permission.READ_CALL_LOG", "android.permission.RECORD_AUDIO",
        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", "android.permission.MANAGE_EXTERNAL_STORAGE",
        "android.permission.PACKAGE_USAGE_STATS", "android.permission.READ_CONTACTS"));

    private static String shortPerm(String p) { return p.replace("android.permission.", ""); }

    private String vtLookup(String sha) {
        String key = Prefs.vtKey(ctx);
        if (key.isEmpty()) return null;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://www.virustotal.com/api/v3/files/" + sha).openConnection();
            c.setRequestProperty("x-apikey", key);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            int code = c.getResponseCode();
            if (code == 404) return "VirusTotal: inconnu";
            if (code != 200) return "VirusTotal: HTTP " + code;
            StringBuilder sb = new StringBuilder();
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            JSONObject st = new JSONObject(sb.toString()).getJSONObject("data").getJSONObject("attributes").getJSONObject("last_analysis_stats");
            return "VirusTotal: " + st.optInt("malicious") + " malveillant, " + st.optInt("suspicious") + " suspect";
        } catch (Exception e) { return "VirusTotal: erreur"; }
    }

    private String scanFiles(String dir) throws Exception {
        List<File> all = new ArrayList<>();
        walk(resolve(dir), all, 60000);
        Set<String> exec = new HashSet<>(Arrays.asList("apk", "exe", "scr", "bat", "cmd", "vbs", "jar", "msi", "com", "pif", "ps1", "sh"));
        Set<String> benign = new HashSet<>(Arrays.asList("jpg", "jpeg", "png", "gif", "pdf", "doc", "docx", "xls", "xlsx", "txt", "mp3", "mp4", "zip", "rar"));
        PackageManager pm = ctx.getPackageManager();
        StringBuilder sb = new StringBuilder();
        int flagged = 0, vt = 0;
        for (File f : all) {
            List<String> why = new ArrayList<>();
            String e = ext(f);
            String n = f.getName().toLowerCase(Locale.ROOT);
            String[] parts = n.split("\\.");
            if (parts.length >= 3 && exec.contains(e) && benign.contains(parts[parts.length - 2])) why.add("امتداد مزدوج مخادع");
            if (benign.contains(e) && !e.equals("zip") && !e.equals("rar")) {
                try (InputStream in = new FileInputStream(f)) {
                    byte[] h = new byte[4];
                    int r = in.read(h);
                    if (r >= 4 && ((h[0] == 'M' && h[1] == 'Z') || (h[0] == 0x7F && h[1] == 'E' && h[2] == 'L' && h[3] == 'F')))
                        why.add("المحتوى برنامج تنفيذي رغم الامتداد ." + e);
                } catch (Exception ignored) { }
            }
            if (e.equals("apk")) {
                PackageInfo pi = pm.getPackageArchiveInfo(f.getAbsolutePath(), PackageManager.GET_PERMISSIONS);
                if (pi != null && pi.requestedPermissions != null) {
                    List<String> bad = new ArrayList<>();
                    for (String p : pi.requestedPermissions) if (DANGEROUS.contains(p)) bad.add(shortPerm(p));
                    if (!bad.isEmpty()) why.add("APK بصلاحيات حساسة: " + bad);
                    if (bad.size() >= 4) why.add("عدد صلاحيات خطيرة مرتفع");
                } else why.add("APK غير قابل للقراءة (تالف أو مشبوه)");
            }
            if ((e.equals("apk") || e.equals("exe") || e.equals("scr") || e.equals("bat") || e.equals("vbs")) && vt < 4) {
                String v = vtLookup(sha256(f, 0));
                if (v != null) { vt++; if (!v.contains(" 0 malveillant, 0 suspect") && !v.contains("inconnu")) why.add(v); }
            }
            if (!why.isEmpty()) {
                flagged++;
                if (flagged <= 40) sb.append("• ").append(rel(f)).append(" → ").append(why).append("\n");
            } else if (exec.contains(e) && flagged < 40) {
                sb.append("• (للمراجعة) ").append(rel(f)).append("\n");
            }
        }
        return all.size() + " ملف تم فحصه، " + flagged + " مشبوه.\n" + (sb.length() == 0 ? "لا شيء مشبوه." : sb.toString())
            + "\nملاحظة: هذا فحص استدلالي وليس مضاد فيروسات كامل. المشبوه يُنقل إلى السلة بدل الحذف.";
    }

    private String scanInstalledApps() {
        PackageManager pm = ctx.getPackageManager();
        List<PackageInfo> l = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (PackageInfo pi : l) {
            ApplicationInfo ai = pi.applicationInfo;
            if (ai == null || (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || pi.packageName.equals(ctx.getPackageName())) continue;
            List<String> bad = new ArrayList<>();
            if (pi.requestedPermissions != null) for (String p : pi.requestedPermissions) if (DANGEROUS.contains(p)) bad.add(shortPerm(p));
            String installer = null;
            try { installer = pm.getInstallerPackageName(pi.packageName); } catch (Exception ignored) { }
            boolean side = installer == null;
            if (bad.size() >= 3 || (side && bad.size() >= 1)) {
                if (n++ < 30) sb.append("• ").append(pm.getApplicationLabel(ai)).append(" (").append(pi.packageName).append(")")
                    .append(side ? " [مثبّت من خارج المتجر]" : "").append(" ").append(bad).append("\n");
            }
        }
        String acc = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        String nl = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
        sb.append("\nخدمات الوصول المفعلة: ").append(acc == null ? "لا شيء" : acc);
        sb.append("\nتطبيقات تقرأ الإشعارات: ").append(nl == null ? "لا شيء" : nl);
        DevicePolicyManager dpm = (DevicePolicyManager) ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
        List<ComponentName> admins = dpm.getActiveAdmins();
        sb.append("\nمسؤولو الجهاز: ").append(admins == null || admins.isEmpty() ? "لا شيء" : admins.toString());
        return n + " تطبيق يستحق المراجعة:\n" + sb;
    }

    private String securityAudit() {
        StringBuilder sb = new StringBuilder();
        sb.append("Android ").append(Build.VERSION.RELEASE).append(", patch sécurité: ").append(Build.VERSION.SECURITY_PATCH).append("\n");
        KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
        sb.append("قفل الشاشة: ").append(km.isDeviceSecure() ? "مفعّل" : "غير مفعّل (خطر)").append("\n");
        try {
            sb.append("USB debugging: ").append(Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1 ? "مفعّل (خطر إن لم تكن مطوراً)" : "مغلق").append("\n");
            sb.append("خيارات المطور: ").append(Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1 ? "مفعّلة" : "مغلقة").append("\n");
        } catch (Exception ignored) { }
        DevicePolicyManager dpm = (DevicePolicyManager) ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
        int enc = dpm.getStorageEncryptionStatus();
        sb.append("تشفير التخزين: ").append(enc == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE || enc == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER ? "مفعّل" : "غير مفعّل/غير معروف").append("\n");
        String[] su = {"/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/app/Superuser.apk", "/data/local/bin/su"};
        boolean root = false;
        for (String p : su) if (new File(p).exists()) root = true;
        sb.append("مؤشرات الروت: ").append(root ? "موجودة (الجهاز قد يكون مُجذّراً)" : "لا شيء").append("\n");
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/sys/fs/selinux/enforce"));
            String v = r.readLine();
            r.close();
            sb.append("SELinux: ").append("1".equals(v) ? "Enforcing (جيد)" : "Permissive (خطر)").append("\n");
        } catch (Exception e) { sb.append("SELinux: غير قابل للقراءة\n"); }
        sb.append("Noyau (lecture seule): ").append(System.getProperty("os.version")).append("\n");
        sb.append("تثبيت من مصادر مجهولة لهذا التطبيق: ").append(Build.VERSION.SDK_INT >= 26 && ctx.getPackageManager().canRequestPackageInstalls() ? "مسموح" : "غير مسموح").append("\n");
        return sb.toString();
    }

    // ---------- messages ----------
    private String findContact(String name) {
        Cursor c = ctx.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?", new String[]{"%" + name + "%"}, null);
        if (c == null) return "ERROR: لا يمكن قراءة جهات الاتصال";
        StringBuilder sb = new StringBuilder();
        int n = 0;
        while (c.moveToNext() && n++ < 6) sb.append(c.getString(0)).append(": ").append(c.getString(1)).append("\n");
        c.close();
        return n == 0 ? "لا توجد جهة اتصال بهذا الاسم" : sb.toString();
    }

    private String sendSms(String number, String text) {
        if (number.isEmpty() || text.isEmpty()) return "ERROR: number/text مطلوبان";
        if (!cf.confirm("إرسال SMS إلى " + number + ":\n\n" + text)) return "ANNULÉ par l'utilisateur";
        SmsManager sm = Build.VERSION.SDK_INT >= 31 ? ctx.getSystemService(SmsManager.class) : SmsManager.getDefault();
        ArrayList<String> parts = sm.divideMessage(text);
        sm.sendMultipartTextMessage(number, null, parts, null, null);
        return "OK: SMS envoyé";
    }

    private String whatsapp(String number, String text, boolean auto) {
        String digits = number.replaceAll("[^0-9]", "");
        if (digits.isEmpty() || text.isEmpty()) return "ERROR: number/text مطلوبان";
        if (!cf.confirm("واتساب إلى " + number + ":\n\n" + text + (auto ? "\n\n(سيُضغط زر الإرسال تلقائياً)" : "\n\n(سيُفتح الحوار فقط وتضغط أنت إرسال)"))) return "ANNULÉ par l'utilisateur";
        try {
            Uri u = Uri.parse("https://wa.me/" + digits + "?text=" + URLEncoder.encode(text, "UTF-8"));
            ctx.startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) { return "ERROR: " + e; }
        if (!auto) return "OK: الحوار مفتوح، بانتظار ضغطك على إرسال";
        if (needSvc()) return "OK: الحوار مفتوح لكن خدمة إمكانية الوصول غير مفعلة، اضغط إرسال بنفسك";
        try { Thread.sleep(4000); } catch (Exception ignored) { }
        boolean sent = GuardianService.inst.clickByText("Send") || GuardianService.inst.clickByText("إرسال") || GuardianService.inst.clickByText("Envoyer");
        return sent ? "OK: تم الضغط على إرسال" : "OK: الحوار مفتوح، لم أجد زر الإرسال، اضغط عليه بنفسك";
    }

    private String dial(String number) {
        ctx.startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return "OK: المُركّب مفتوح، اضغط اتصال";
    }

    private String uiClick(String text) {
        if (needSvc()) return "ERROR: خدمة إمكانية الوصول غير مفعلة (الإعدادات)";
        String lo = text.toLowerCase(Locale.ROOT);
        boolean sensitive = lo.contains("send") || lo.contains("إرسال") || lo.contains("envoyer") || lo.contains("pay")
            || lo.contains("buy") || lo.contains("delete") || lo.contains("حذف") || lo.contains("supprimer")
            || lo.contains("install") || lo.contains("تثبيت") || lo.contains("confirm") || lo.contains("تأكيد");
        if (sensitive && !cf.confirm("النقر على الزر: «" + text + "» داخل التطبيق الحالي؟")) return "ANNULÉ par l'utilisateur";
        return GuardianService.inst.clickByText(text) ? "OK" : "ERROR: العنصر غير موجود";
    }
}
