package ma.epoxymaroc.guardian;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

public class Prefs {
    // id, label, type, baseUrl, model
    public static final String[][] PROVIDERS = {
        {"deepseek", "DeepSeek", "openai", "https://api.deepseek.com/v1", "deepseek-chat"},
        {"claude", "Claude (Anthropic)", "anthropic", "https://api.anthropic.com/v1", "claude-sonnet-5-5"},
        {"openai", "OpenAI", "openai", "https://api.openai.com/v1", "gpt-4o-mini"},
        {"gemini", "Google Gemini", "gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash"},
        {"groq", "Groq", "openai", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"},
        {"mistral", "Mistral", "openai", "https://api.mistral.ai/v1", "mistral-large-latest"},
        {"openrouter", "OpenRouter", "openai", "https://openrouter.ai/api/v1", "openrouter/auto"},
        {"together", "Together AI", "openai", "https://api.together.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct-Turbo"},
        {"xai", "xAI (Grok)", "openai", "https://api.x.ai/v1", "grok-4"},
        {"ollama", "Ollama / serveur local", "openai", "http://192.168.1.10:11434/v1", "llama3.1"},
        {"custom", "Autre (compatible OpenAI)", "openai", "https://", ""}
    };

    static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("guardian", Context.MODE_PRIVATE);
    }

    public static String[] provider(String id) {
        for (String[] p : PROVIDERS) if (p[0].equals(id)) return p;
        return PROVIDERS[0];
    }

    public static String active(Context c) {
        return sp(c).getString("active", "deepseek");
    }

    public static void setActive(Context c, String id) {
        sp(c).edit().putString("active", id).apply();
    }

    public static String getKey(Context c, String id) { return sp(c).getString("key_" + id, ""); }
    public static String getUrl(Context c, String id) { return sp(c).getString("url_" + id, provider(id)[3]); }
    public static String getModel(Context c, String id) { return sp(c).getString("model_" + id, provider(id)[4]); }

    public static void save(Context c, String id, String key, String url, String model) {
        sp(c).edit().putString("key_" + id, key.trim()).putString("url_" + id, url.trim())
            .putString("model_" + id, model.trim()).apply();
    }

    /** Plusieurs clés possibles, séparées par virgule / espace / retour à la ligne. */
    public static List<String> getKeys(Context c, String id) {
        List<String> out = new ArrayList<>();
        for (String k : getKey(c, id).split("[,\\s]+")) if (!k.trim().isEmpty()) out.add(k.trim());
        return out;
    }

    public static boolean hasFallbackFlag(Context c, String id) { return sp(c).contains("fb_" + id); }
    public static boolean getFallback(Context c, String id) {
        return sp(c).getBoolean("fb_" + id, !getKeys(c, id).isEmpty());
    }
    public static void setFallback(Context c, String id, boolean v) { sp(c).edit().putBoolean("fb_" + id, v).apply(); }

    public static String vtKey(Context c) { return sp(c).getString("vt_key", ""); }
    public static void setVtKey(Context c, String k) { sp(c).edit().putString("vt_key", k.trim()).apply(); }
}
