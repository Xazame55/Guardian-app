package ma.epoxymaroc.guardian;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

public class SettingsActivity extends Activity {
    private Spinner spinner;
    private EditText url, model, key, vt;
    private android.widget.CheckBox fb;
    private TextView result;
    private int current = 0;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView label(String t) {
        TextView x = new TextView(this);
        x.setText(t);
        x.setTextColor(MainActivity.MID);
        x.setTextSize(13);
        x.setPadding(0, dp(14), 0, dp(2));
        return x;
    }

    private EditText field(boolean secret) {
        EditText e = new EditText(this);
        e.setTextColor(MainActivity.STEEL);
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setSingleLine(true);
        e.setInputType(secret ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD) : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        return e;
    }

    private Button button(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(MainActivity.NAVY);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(18), dp(18), dp(18), dp(40));
        sv.addView(l);

        TextView h = new TextView(this);
        h.setText("الإعدادات");
        h.setTextColor(MainActivity.HAZARD);
        h.setTextSize(22);
        l.addView(h);

        l.addView(label("محرك الذكاء الاصطناعي"));
        spinner = new Spinner(this);
        List<String> names = new ArrayList<>();
        for (String[] p : Prefs.PROVIDERS) names.add(p[1]);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names);
        spinner.setAdapter(ad);
        for (int i = 0; i < Prefs.PROVIDERS.length; i++) if (Prefs.PROVIDERS[i][0].equals(Prefs.active(this))) current = i;
        spinner.setSelection(current);
        l.addView(spinner);

        l.addView(label("مفتاح API (يمكن إضافة عدة مفاتيح مفصولة بفاصلة، يُستعمل التالي عند نفاد الأول)"));
        key = field(true);
        l.addView(key);
        l.addView(label("النموذج (Model)"));
        model = field(false);
        l.addView(model);
        l.addView(label("عنوان الخادم (Base URL)"));
        url = field(false);
        l.addView(url);

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { current = pos; load(); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });

        fb = new android.widget.CheckBox(this);
        fb.setText("استعمله كمحرك احتياطي تلقائياً عند نفاد الرصيد أو حدوث خطأ");
        fb.setTextColor(MainActivity.STEEL);
        l.addView(fb);

        l.addView(button("حفظ واستعمال هذا المحرك", v -> { save(); toast("تم الحفظ"); }));
        l.addView(button("اختبار الاتصال", v -> test()));
        result = new TextView(this);
        result.setTextColor(MainActivity.STEEL);
        result.setTextIsSelectable(true);
        l.addView(result);

        l.addView(label("VirusTotal (اختياري لفحص الملفات المشبوهة بالبصمة)"));
        vt = field(true);
        vt.setText(Prefs.vtKey(this));
        l.addView(vt);

        l.addView(label("الصلاحيات (فعّل ما تحتاجه فقط)"));
        l.addView(button("الوصول إلى كل الملفات", v -> allFiles()));
        l.addView(button("جهات الاتصال والرسائل SMS", v -> requestPermissions(new String[]{
            Manifest.permission.READ_CONTACTS, Manifest.permission.SEND_SMS,
            Manifest.permission.READ_EXTERNAL_STORAGE}, 1)));
        l.addView(button("تفعيل خدمة إمكانية الوصول (للتحكم بالتطبيقات)", v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        TextView note = new TextView(this);
        note.setText("المفاتيح تُخزَّن داخل التطبيق فقط على هاتفك ولا تُرسل إلا إلى المحرك الذي اخترته.");
        note.setTextColor(MainActivity.MID);
        note.setTextSize(12);
        note.setPadding(0, dp(16), 0, 0);
        l.addView(note);

        setContentView(sv);
        load();
    }

    private void load() {
        String id = Prefs.PROVIDERS[current][0];
        key.setText(Prefs.getKey(this, id));
        model.setText(Prefs.getModel(this, id));
        url.setText(Prefs.getUrl(this, id));
        fb.setChecked(Prefs.getFallback(this, id));
    }

    private void save() {
        String id = Prefs.PROVIDERS[current][0];
        Prefs.save(this, id, key.getText().toString(), url.getText().toString(), model.getText().toString());
        Prefs.setActive(this, id);
        Prefs.setFallback(this, id, fb.isChecked());
        Prefs.setVtKey(this, vt.getText().toString());
    }

    private void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_SHORT).show(); }

    private void test() {
        save();
        result.setText("…");
        new Thread(() -> {
            String out;
            try {
                List<String[]> m = new ArrayList<>();
                m.add(new String[]{"user", "قل فقط: جاهز"});
                out = "✔ " + Ai.chat(this, "Réponds brièvement.", m, false).trim();
            } catch (Exception e) {
                out = "✘ " + e.getMessage();
            }
            final String o = out;
            runOnUiThread(() -> result.setText(o));
        }).start();
    }

    private void allFiles() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (Environment.isExternalStorageManager()) { toast("مفعّل مسبقاً"); return; }
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2);
        }
    }
}
