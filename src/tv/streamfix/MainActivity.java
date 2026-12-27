package tv.streamfix;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final int PAPER = 0xffeef6ff, MUTED = 0xffa4b9ca, MINT = 0xff65e8c8;
    private static final int INK = 0xff091621, PANEL = 0xff132636, FIELD = 0xff20394b;
    private EditText server;
    private TextView state, hint, requests, repairs, failures;
    private Button start, stop;
    private boolean invalid;
    private final Runnable tick = new Runnable() {
        public void run() {
            refresh();
            state.postDelayed(this, 750);
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = stack(false);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff0c212f, INK, 0xff0d1d2b}));
        root.setPadding(dp(48), dp(25), dp(48), dp(18));
        setContentView(root);

        LinearLayout bar = row(root, 46, 0);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.icon);
        bar.addView(icon, dp(40), dp(40));
        bar.addView(text("  StreamFix", 26, PAPER, true), weight(1));
        state = text("", 15, MINT, true);
        state.setGravity(Gravity.CENTER);
        bar.addView(state, dp(130), dp(34));

        LinearLayout main = row(root, 275, 25);
        LinearLayout left = setupPanel(main, 1.16f, 0);
        label(left, "01    PROVIDER", 14, MINT, 0);
        label(left, "Xtream server", 24, PAPER, 10);
        server = new EditText(this);
        server.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        server.setSingleLine(true);
        server.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        server.setTextColor(PAPER);
        server.setHintTextColor(MUTED);
        server.setTextSize(17);
        server.setHint("https://provider.example:8443");
        server.setText(StreamService.origin(this));
        server.setBackground(focus(INK));
        server.setPadding(dp(14), 0, dp(14), 0);
        server.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        server.setSaveEnabled(false);
        add(left, server, 48, 14);
        hint = label(left, "", 14, MUTED, 7);
        LinearLayout controls = row(left, 46, 19);
        start = button(controls, "Start", 0);
        stop = button(controls, "Stop", 12);
        start.setOnClickListener(v -> {
            try {
                String origin = Relay.validate(server.getText().toString());
                invalid = false;
                StreamService.enable(this, origin);
                server.setText(origin);
                stop.requestFocus();
            } catch (IllegalArgumentException badUrl) {
                invalid = true;
                server.requestFocus();
            }
            refresh();
        });
        stop.setOnClickListener(v -> {
            invalid = false;
            StreamService.disable(this);
            start.requestFocus();
        });
        server.setOnEditorActionListener((v, action, event) -> {
            start.requestFocus();
            return false;
        });

        LinearLayout right = setupPanel(main, 1, 18);
        label(right, "02    TIVIMATE", 14, MINT, 0);
        label(right, "Local server", 24, PAPER, 10);
        TextView address = label(right, Relay.ADDRESS, 19, PAPER, 14);
        address.setTypeface(Typeface.MONOSPACE);
        address.setBackground(box(INK, 0));
        address.setGravity(Gravity.CENTER);
        address.getLayoutParams().height = dp(48);
        TextView help = label(right, "Use this address in Xtream Codes. Keep your username and password there. Select MPEG-TS for live TV.", 16, MUTED, 15);
        help.setLineSpacing(dp(2), 1);

        LinearLayout counters = row(root, 85, 18);
        requests = metric(counters, "Requests", 0);
        repairs = metric(counters, "Keyframes repaired", 16);
        failures = metric(counters, "Request errors", 16);
        LinearLayout footer = row(root, 38, 9);
        CheckBox boot = new CheckBox(this);
        boot.setText("  Resume after reboot");
        boot.setTextSize(15);
        boot.setTextColor(PAPER);
        boot.setChecked(StreamService.bootEnabled(this));
        boot.setOnCheckedChangeListener((button, checked) -> StreamService.setBootEnabled(this, checked));
        boot.setBackground(focus(INK));
        footer.addView(boot, dp(219), -1);
        footer.addView(text("    Only if running when the TV turns off. Stop disables the relay.", 14, MUTED, false),
                weight(1));
        if (server.length() > 0) start.requestFocus();
        else server.requestFocus();
    }

    private void refresh() {
        Relay relay = StreamService.active;
        boolean running = relay != null;
        state.setText(running ? "●  Running" : "○  Stopped");
        state.setTextColor(running ? MINT : MUTED);
        state.setBackground(box(running ? 0xff143c3c : FIELD, 0));
        String error = invalid ? "Enter http:// or https:// and a host, with optional port." : StreamService.problem;
        hint.setText(error == null ? "Server only. Leave out login details and paths." : error);
        hint.setTextColor(error == null ? MUTED : 0xffffb195);
        requests.setText(String.valueOf(running ? relay.requests.get() : 0));
        repairs.setText(String.valueOf(running ? relay.repairs.get() : 0));
        failures.setText(String.valueOf(running ? relay.failures.get() : 0));
        start.setText(running ? "Restart" : "Start");
        stop.setAlpha(running ? 1f : .65f);
    }

    @Override protected void onResume() { super.onResume(); tick.run(); }
    @Override protected void onPause() { state.removeCallbacks(tick); super.onPause(); }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private GradientDrawable box(int color, int stroke) {
        GradientDrawable box = new GradientDrawable();
        box.setCornerRadius(dp(10));
        box.setColor(color);
        if (stroke != 0) box.setStroke(dp(2), stroke);
        return box;
    }

    private StateListDrawable focus(int normal) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, box(0xff19565c, MINT));
        states.addState(new int[0], box(normal, 0));
        return states;
    }

    private LinearLayout.LayoutParams weight(float fraction) {
        return new LinearLayout.LayoutParams(0, -1, fraction);
    }

    private LinearLayout stack(boolean horizontal) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void add(LinearLayout parent, View view, int height, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, height < 0 ? -2 : dp(height));
        params.topMargin = dp(margin);
        parent.addView(view, params);
    }

    private LinearLayout row(LinearLayout parent, int height, int margin) {
        LinearLayout layout = stack(true);
        add(parent, layout, height, margin);
        return layout;
    }

    private LinearLayout panel(LinearLayout parent, float fraction, int margin) {
        LinearLayout layout = stack(false);
        layout.setBackground(box(PANEL, 0));
        layout.setPadding(dp(23), 0, dp(23), 0);
        LinearLayout.LayoutParams params = weight(fraction);
        params.leftMargin = dp(margin);
        parent.addView(layout, params);
        return layout;
    }

    private LinearLayout setupPanel(LinearLayout parent, float fraction, int margin) {
        LinearLayout layout = panel(parent, fraction, margin);
        layout.setGravity(Gravity.TOP);
        layout.setPadding(dp(23), dp(28), dp(23), 0);
        return layout;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private TextView label(LinearLayout layout, String value, int size, int color, int margin) {
        TextView view = text(value, size, color, color != MUTED);
        add(layout, view, -1, margin);
        return view;
    }

    private TextView metric(LinearLayout parent, String title, int margin) {
        LinearLayout card = panel(parent, 1, margin);
        label(card, title, 14, MUTED, 0);
        return label(card, "0", 25, PAPER, 2);
    }

    private Button button(LinearLayout parent, String title, int margin) {
        Button button = new Button(this);
        button.setText(title);
        button.setTextSize(17);
        button.setTextColor(PAPER);
        button.setAllCaps(false);
        button.setBackground(focus(FIELD));
        LinearLayout.LayoutParams params = weight(1);
        params.leftMargin = dp(margin);
        parent.addView(button, params);
        return button;
    }
}
