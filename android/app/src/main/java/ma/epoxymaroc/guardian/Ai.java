package ma.epoxymaroc.guardian;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/** Client multi-fournisseurs : API compatibles OpenAI, Anthropic et Gemini. */
public class Ai {

    /** msgs : liste de {role, content} avec role = user | assistant */
    public static String chat(Context c, String system, List<String[]> msgs) throws Exception {
        String id = Prefs.active(c);
        String[] p = Prefs.provider(id);
        String type = p[2];
        String key = Prefs.getKey(c, id);
        String base = Prefs.getUrl(c, id);
        String model = Prefs.getModel(c, id);
        if (key.isEmpty() && !id.equals("ollama") && !id.equals("custom")) {
            throw new Exception("مفتاح API غير موجود. افتح الإعدادات وأدخل مفتاح " + p[1]);
        }
        List<String[]> m = normalize(msgs);
        if (type.equals("anthropic")) return anthropic(base, key, model, system, m);
        if (type.equals("gemini")) return gemini(base, key, model, system, m);
        return openai(base, key, model, system, m);
    }

    /** Fusionne les messages consécutifs du même rôle et force le premier message à être « user ». */
    static List<String[]> normalize(List<String[]> in) {
        List<String[]> out = new ArrayList<>();
        for (String[] m : in) {
            if (!out.isEmpty() && out.get(out.size() - 1)[0].equals(m[0])) {
                String[] last = out.get(out.size() - 1);
                last[1] = last[1] + "\n\n" + m[1];
            } else {
                out.add(new String[]{m[0], m[1]});
            }
        }
        while (!out.isEmpty() && !out.get(0)[0].equals("user")) out.remove(0);
        return out;
    }

    static String openai(String base, String key, String model, String system, List<String[]> m) throws Exception {
        JSONArray arr = new JSONArray();
        arr.put(new JSONObject().put("role", "system").put("content", system));
        for (String[] x : m) arr.put(new JSONObject().put("role", x[0]).put("content", x[1]));
        JSONObject body = new JSONObject().put("model", model).put("messages", arr).put("temperature", 0.3);
        String url = trim(base) + "/chat/completions";
        String res = post(url, body.toString(), "Authorization", key.isEmpty() ? "" : "Bearer " + key, null, null);
        JSONObject o = new JSONObject(res);
        return o.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", "");
    }

    static String anthropic(String base, String key, String model, String system, List<String[]> m) throws Exception {
        JSONArray arr = new JSONArray();
        for (String[] x : m) arr.put(new JSONObject().put("role", x[0]).put("content", x[1]));
        JSONObject body = new JSONObject().put("model", model).put("max_tokens", 2048)
            .put("system", system).put("messages", arr);
        String res = post(trim(base) + "/messages", body.toString(), "x-api-key", key,
            "anthropic-version", "2023-06-01");
        JSONObject o = new JSONObject(res);
        JSONArray content = o.getJSONArray("content");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < content.length(); i++) {
            JSONObject b = content.getJSONObject(i);
            if ("text".equals(b.optString("type"))) sb.append(b.optString("text"));
        }
        return sb.toString();
    }

    static String gemini(String base, String key, String model, String system, List<String[]> m) throws Exception {
        JSONArray contents = new JSONArray();
        for (String[] x : m) {
            String role = x[0].equals("assistant") ? "model" : "user";
            contents.put(new JSONObject().put("role", role)
                .put("parts", new JSONArray().put(new JSONObject().put("text", x[1]))));
        }
        JSONObject body = new JSONObject().put("contents", contents)
            .put("systemInstruction", new JSONObject()
                .put("parts", new JSONArray().put(new JSONObject().put("text", system))));
        String url = trim(base) + "/models/" + model + ":generateContent?key=" + URLEncoder.encode(key, "UTF-8");
        String res = post(url, body.toString(), null, null, null, null);
        JSONObject o = new JSONObject(res);
        JSONArray parts = o.getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) sb.append(parts.getJSONObject(i).optString("text"));
        return sb.toString();
    }

    static String trim(String s) {
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    static String post(String url, String body, String h1, String v1, String h2, String v2) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setRequestMethod("POST");
        con.setConnectTimeout(20000);
        con.setReadTimeout(90000);
        con.setDoOutput(true);
        con.setRequestProperty("Content-Type", "application/json");
        if (h1 != null && v1 != null && !v1.isEmpty()) con.setRequestProperty(h1, v1);
        if (h2 != null && v2 != null) con.setRequestProperty(h2, v2);
        try (OutputStream os = con.getOutputStream()) { os.write(body.getBytes("UTF-8")); }
        int code = con.getResponseCode();
        InputStream is = code >= 400 ? con.getErrorStream() : con.getInputStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(is, "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
            }
        }
        if (code >= 400) {
            String e = sb.toString();
            if (e.length() > 400) e = e.substring(0, 400);
            throw new Exception("HTTP " + code + ": " + e);
        }
        return sb.toString();
    }
}
