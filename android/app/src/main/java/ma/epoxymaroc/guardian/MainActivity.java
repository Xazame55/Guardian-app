package ma.epoxymaroc.guardian;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    static final int NAVY = Color.parseColor("#0E2233");
    static final int PANEL = Color.parseColor("#17324A");
    static final int STEEL = Color.parseColor("#DCE6EE");
    static final int MID = Color.parseColor("#7C93A8");
    static final int HAZARD = Color.parseColor("#F2C230");

    private LinearLayout chat;
    private ScrollView scroll;
    private EditText input;
    private Button sendBtn;
    private TextView status;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private Agent agent;
    private boolean busy = false;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        agent = new Agent(this, new Tools(this, this::confirm));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(NAVY);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(12), dp(8), dp(12));
        TextView title = new TextView(this);
        title.setText("Guardian");
        title.setTextColor(HAZARD);
        title.setTextSize(20);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        bar.addView(barButton("مسح", v -> { agent.clear(); chat.removeAllViews(); welcome(); }));
        bar.addView(barButton("الإعدادات", v -> startActivity(new Intent(this, SettingsActivity.class))));
        root.addView(bar);

        scroll = new ScrollView(this);
        chat = new LinearLayout(this);
        chat.setOrientation(LinearLayout.VERTICAL);
        chat.setPadding(dp(12), dp(4), dp(12), dp(12));
        scroll.addView(chat);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        status = new TextView(this);
        status.setTextColor(MID);
        status.setTextSize(12);
        status.setPadding(dp(16), 0, dp(16), dp(4));
        root.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(6), dp(8), dp(10));
        input = new EditText(this);
        input.setHint("اكتب أمراً…");
        input.setHintTextColor(MID);
        input.setTextColor(STEEL);
        input.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(4);
        input.setBackground(round(PANEL, 22));
        input.setPadding(dp(16), dp(10), dp(16), dp(10));
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        Button mic = barButton("🎤", v -> startVoice());
        row.addView(mic);
        sendBtn = new Button(this);
        sendBtn.setText("إرسال");
        sendBtn.setTextColor(NAVY);
        sendBtn.setBackground(round(HAZARD, 22));
        sendBtn.setOnClickListener(v -> send());
        row.addView(sendBtn, new LinearLayout.LayoutParams(-2, dp(44)));
        root.addView(row);

        setContentView(root);
        welcome();
    }

    private Button barButton(String t, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(t);
        x.setTextColor(STEEL);
        x.setBackgroundColor(Color.TRANSPARENT);
        x.setAllCaps(false);
        x.setOnClickListener(l);
        return x;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private void welcome() {
        bubble("مرحباً، أنا Guardian. يمكنني ترتيب ملفاتك، حذف المكرر، فحص الملفات المشبوهة، تدقيق أمان هاتفك، فتح التطبيقات، وكتابة الرسائل (لا أرسل شيئاً دون موافقتك).\n\n"
            + "ابدأ من الإعدادات: اختر محرك الذكاء الاصطناعي وأدخل مفتاح API.", false);
    }

    private void bubble(String text, boolean mine) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        t.setTextIsSelectable(true);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setTextColor(mine ? NAVY : STEEL);
        t.setBackground(round(mine ? HAZARD : PANEL, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(8);
        lp.gravity = mine ? Gravity.END : Gravity.START;
        lp.setMarginStart(mine ? dp(48) : 0);
        lp.setMarginEnd(mine ? 0 : dp(48));
        chat.addView(t, lp);
        scrollDown();
    }

    private void toolLine(String text) {
        TextView t = new TextView(this);
        t.setText("⚙ " + text);
        t.setTextSize(12);
        t.setTextColor(MID);
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setPadding(dp(6), dp(4), dp(6), 0);
        chat.addView(t);
        scrollDown();
    }

    private void scrollDown() { scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }

    private void setBusy(boolean b, String s) {
        busy = b;
        status.setText(s);
        sendBtn.setEnabled(!b);
    }

    private void send() {
        String text = input.getText().toString().trim();
        if (text.isEmpty() || busy) return;
        input.setText("");
        bubble(text, true);
        setBusy(true, "…يفكر");
        exec.execute(() -> agent.ask(text, new Agent.Listener() {
            @Override public void onSay(String t) { ui.post(() -> { bubble(t, false); setBusy(false, ""); }); }
            @Override public void onTool(String d) { ui.post(() -> { toolLine(d); status.setText("…ينفّذ"); }); }
            @Override public void onError(String m) { ui.post(() -> { bubble("خطأ: " + m, false); setBusy(false, ""); }); }
        }));
    }

    /** Appelé depuis le thread de l'agent : affiche un dialogue et attend la réponse. */
    private boolean confirm(String msg) {
        final boolean[] res = {false};
        final CountDownLatch latch = new CountDownLatch(1);
        ui.post(() -> new AlertDialog.Builder(MainActivity.this)
            .setTitle("تأكيد")
            .setMessage(msg)
            .setCancelable(false)
            .setPositiveButton("موافق", (d, w) -> { res[0] = true; latch.countDown(); })
            .setNegativeButton("إلغاء", (d, w) -> latch.countDown())
            .show());
        try { latch.await(180, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        return res[0];
    }

    private void startVoice() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar");
        try {
            startActivityForResult(i, 77);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "التعرف على الصوت غير متوفر في هذا الهاتف", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 77 && res == RESULT_OK && data != null) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) input.setText(r.get(0));
        }
    }
}
