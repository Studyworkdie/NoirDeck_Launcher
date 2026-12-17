package sk.noirdeck.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class HomeActivity extends Activity {
    private final int BG = Color.rgb(16,17,15), PANEL = Color.rgb(31,32,28), CREAM = Color.rgb(232,222,195), RED = Color.rgb(211,82,66), MUTED = Color.rgb(157,153,140);
    private LinearLayout root;
    private TextView timeView, dateView;

    // Keeps the clock current: refreshed on every resume and once per minute while the home screen is visible.
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            clock.postDelayed(this, 60000 - System.currentTimeMillis() % 60000);
        }
    };

    private static class AppEntry {
        final String label, pkg;
        AppEntry(String label, String pkg) { this.label = label; this.pkg = pkg; }
    }

    private int dp(float n) { return (int)(n * getResources().getDisplayMetrics().density + 0.5f); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            getWindow().setStatusBarColor(BG);
            getWindow().setNavigationBarColor(BG);
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setBackgroundColor(BG);
            root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(18), dp(18), dp(18), dp(28));
            scroll.addView(root);
            if (Build.VERSION.SDK_INT >= 30) {
                // Edge-to-edge: the content is drawn behind the status and navigation bars (enforced on Android 15+).
                // Pad it by the system bar and cutout sizes so the top row and the bottom label stay visible.
                getWindow().setDecorFitsSystemWindows(false);
                scroll.setOnApplyWindowInsetsListener((v, insets) -> {
                    Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    root.setPadding(dp(18) + bars.left, dp(18) + bars.top, dp(18) + bars.right, dp(28) + bars.bottom);
                    return insets;
                });
            }
            setContentView(scroll);
            if (Build.VERSION.SDK_INT >= 33) {
                // Back must not close the home screen (Android 13+ predictive back).
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> { });
            }
            buildHome();
        } catch (Throwable t) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            TextView err = new TextView(this);
            err.setText("ERROR:\n" + sw.toString());
            err.setTextColor(Color.RED);
            err.setBackgroundColor(Color.BLACK);
            err.setPadding(30, 30, 30, 30);
            setContentView(err);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        clock.removeCallbacks(clockTick);
        clockTick.run(); // updates the clock now and schedules the next minute
    }

    @Override
    protected void onPause() {
        super.onPause();
        clock.removeCallbacks(clockTick);
    }

    @Override
    public void onBackPressed() {
        // Intentionally empty: Back does nothing on the home screen.
    }

    private void updateClock() {
        if (timeView == null || dateView == null) return;
        Date now = new Date();
        timeView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
        dateView.setText(new SimpleDateFormat("EEEE  /  d MMMM", Locale.getDefault()).format(now).toUpperCase(Locale.getDefault()));
    }

    private GradientDrawable shape(int color, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(5));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private void gap(int h) {
        View v = new View(this);
        root.addView(v, new LinearLayout.LayoutParams(1, dp(h)));
    }

    private TextView heading(String s) {
        TextView t = text(s.toUpperCase(Locale.ROOT), 11, MUTED, true);
        t.setLetterSpacing(.14f);
        return t;
    }

    private LinearLayout panel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(14), dp(13), dp(14), dp(13));
        p.setBackground(shape(PANEL, Color.rgb(77,72,61)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        root.addView(p, lp);
        return p;
    }

    private void buildHome() {
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView brand = text("NOIRDECK  /  001", 12, CREAM, true);
        brand.setLetterSpacing(.16f);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(text("●  SYSTEM ONLINE", 10, RED, true));
        root.addView(top);
        gap(24);
        timeView = text("", 54, CREAM, true);
        root.addView(timeView);
        dateView = text("", 11, MUTED, true);
        root.addView(dateView);
        updateClock();
        gap(18);
        LinearLayout weather = panel();
        weather.setOrientation(LinearLayout.HORIZONTAL);
        weather.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(heading("LOCAL CONDITIONS"));
        left.addView(text("Weather panel", 20, CREAM, true));
        left.addView(text("Connect a weather provider to show live data", 10, MUTED, false));
        weather.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        weather.addView(text("☁", 34, CREAM, false));
        gap(2);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        miniPanel(row, "NOW PLAYING", "No track selected", "♫");
        miniPanel(row, "QUICK STATUS", "Battery • network", "◈");
        root.addView(row);
        gap(5);
        LinearLayout news = panel();
        news.addView(heading("SIGNAL / TECHNOLOGY"));
        news.addView(text("The daily brief", 21, CREAM, true));
        news.addView(text("Your headlines will appear here when a news source is connected.", 12, MUTED, false));
        news.addView(text("01   TECHNOLOGY     /     02   SCIENCE     /     03   WORLD", 9, RED, true));
        LinearLayout markets = panel();
        markets.addView(heading("MARKET WATCH"));
        marketLine(markets, "BTC / USD", "—", "LIVE DATA NOT CONNECTED");
        marketLine(markets, "ETH / USD", "—", "LIVE DATA NOT CONNECTED");
        marketLine(markets, "S&P 500", "—", "LIVE DATA NOT CONNECTED");
        TextView appIndex = text("OPEN APP INDEX     ↗", 10, CREAM, true);
        appIndex.setLetterSpacing(.16f);
        appIndex.setPadding(dp(2), dp(16), dp(2), dp(16));
        appIndex.setOnClickListener(v -> showApps());
        root.addView(appIndex);
        root.addView(text("NOIRDECK  •  PERSONAL HOME SYSTEM", 9, MUTED, true));
    }

    private void miniPanel(LinearLayout parent, String title, String sub, String symbol) {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(12), dp(12), dp(12), dp(12));
        p.setBackground(shape(PANEL, Color.rgb(77,72,61)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(0, 0, dp(5), dp(8));
        parent.addView(p, lp);
        p.addView(text(symbol, 24, RED, true));
        p.addView(text(title, 10, CREAM, true));
        p.addView(text(sub, 9, MUTED, false));
    }

    private void marketLine(LinearLayout p, String name, String value, String note) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(9), 0, dp(9));
        TextView n = text(name, 12, CREAM, true);
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(text(value, 16, CREAM, true));
        p.addView(r);
        p.addView(text(note, 8, MUTED, false));
    }

    private void showApps() {
        PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<AppEntry> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(mainIntent, 0)) {
            String pkg = ri.activityInfo.packageName;
            // Skip this launcher itself and packages that expose several launcher entries.
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            apps.add(new AppEntry(ri.loadLabel(pm).toString(), pkg));
        }
        Collections.sort(apps, (a, b) -> a.label.compareToIgnoreCase(b.label));
        String[] labels = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) labels[i] = apps.get(i).label;
        new AlertDialog.Builder(this)
            .setTitle("All applications")
            .setItems(labels, (d, which) -> launch(apps.get(which).pkg))
            .setNegativeButton("Close", null)
            .show();
    }

    private void launch(String pkg) {
        Intent in = getPackageManager().getLaunchIntentForPackage(pkg);
        if (in == null) return;
        try {
            startActivity(in);
        } catch (ActivityNotFoundException | SecurityException e) {
            // App is disabled or cannot be launched right now; nothing else to do.
        }
    }
}
