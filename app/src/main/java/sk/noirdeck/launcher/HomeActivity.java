package sk.noirdeck.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HomeActivity extends Activity {
    // Weather location (Open-Meteo, no API key). Default is Bratislava; change to your city.
    private static final double LAT = 48.1486, LON = 17.1077;
    private static final long REFRESH_MS = 10 * 60 * 1000L;
    private static final String UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 NoirDeck/1.0";

    private final int BG = Color.rgb(16,17,15), PANEL = Color.rgb(31,32,28), CREAM = Color.rgb(232,222,195), RED = Color.rgb(211,82,66), MUTED = Color.rgb(157,153,140), EDGE = Color.rgb(77,72,61);
    private LinearLayout root;
    private boolean built;
    private TextView timeView, dateView;
    private TextView statusBattery, statusNet;
    private TextView weatherTemp, weatherDesc, weatherTime;
    private final TextView[] quotePrice = new TextView[3], quoteChange = new TextView[3]; // 0 BTC, 1 ETH, 2 S&P 500
    private TextView marketStamp;
    private final TextView[] newsTitle = new TextView[3], newsMeta = new TextView[3];
    private final String[] newsUrl = new String[3];
    private long lastRefresh = 0;
    private final ExecutorService net = Executors.newFixedThreadPool(3);

    // Keeps the clock and status current, and refreshes the live data every 10 minutes while visible.
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            updateStatus();
            if (System.currentTimeMillis() - lastRefresh > REFRESH_MS) refreshAll();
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
        clockTick.run(); // updates clock and status now, refreshes live data if stale, schedules the next minute
    }

    @Override
    protected void onPause() {
        super.onPause();
        clock.removeCallbacks(clockTick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        net.shutdownNow();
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

    // Battery and network are read locally, no network request needed.
    private void updateStatus() {
        if (statusBattery == null || statusNet == null) return;
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat != null) {
            int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            int st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
            if (level >= 0 && scale > 0) {
                statusBattery.setText((level * 100 / scale) + " %" + (charging ? "  ·  charging" : ""));
            }
        }
        statusNet.setText(networkName());
    }

    private String networkName() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return "Unknown";
        Network active = cm.getActiveNetwork();
        if (active == null) return "Offline";
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        if (caps == null) return "Connected";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "Mobile data";
        return "Connected";
    }

    private void refreshAll() {
        if (!built) return;
        lastRefresh = System.currentTimeMillis();
        net.execute(this::loadWeather);
        net.execute(this::loadCrypto);
        net.execute(this::loadIndex);
        net.execute(this::loadNews);
    }

    // ----- Live data. Each loader runs on the background executor and posts results to the UI thread. -----

    private void loadWeather() {
        try {
            JSONObject cur = new JSONObject(httpGet("https://api.open-meteo.com/v1/forecast?latitude=" + LAT
                + "&longitude=" + LON + "&current=temperature_2m,weather_code&timezone=auto")).getJSONObject("current");
            final String temp = Math.round(cur.getDouble("temperature_2m")) + " °C";
            final String desc = weatherLabel(cur.getInt("weather_code"));
            runOnUiThread(() -> {
                weatherTemp.setText(temp);
                weatherDesc.setText(desc);
                weatherTime.setText("Updated " + stamp() + "  ·  tap to refresh");
            });
        } catch (Exception e) {
            runOnUiThread(() -> {
                weatherTemp.setText("—");
                weatherDesc.setText("Unavailable");
                weatherTime.setText("Tap to retry");
            });
        }
    }

    private void loadCrypto() {
        try {
            JSONObject j = new JSONObject(httpGet("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=usd&include_24hr_change=true"));
            JSONObject btc = j.getJSONObject("bitcoin");
            JSONObject eth = j.getJSONObject("ethereum");
            double bp = btc.getDouble("usd"), bc = btc.getDouble("usd_24h_change");
            double ep = eth.getDouble("usd"), ec = eth.getDouble("usd_24h_change");
            runOnUiThread(() -> {
                setQuote(0, bp, bc);
                setQuote(1, ep, ec);
                marketStamp.setText("Updated " + stamp() + "  ·  tap to refresh");
            });
        } catch (Exception e) {
            runOnUiThread(() -> {
                setQuoteError(0);
                setQuoteError(1);
            });
        }
    }

    private void loadIndex() {
        try {
            JSONObject meta = new JSONObject(httpGet("https://query1.finance.yahoo.com/v8/finance/chart/%5EGSPC?range=1d&interval=1d"))
                .getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta");
            double price = meta.getDouble("regularMarketPrice");
            double prev = meta.getDouble("chartPreviousClose");
            double change = (price - prev) / prev * 100;
            runOnUiThread(() -> {
                setQuote(2, price, change);
                marketStamp.setText("Updated " + stamp() + "  ·  tap to refresh");
            });
        } catch (Exception e) {
            runOnUiThread(() -> setQuoteError(2));
        }
    }

    private void loadNews() {
        try {
            JSONArray ids = new JSONArray(httpGet("https://hacker-news.firebaseio.com/v0/topstories.json"));
            for (int i = 0; i < 3; i++) {
                long id = ids.getLong(i);
                JSONObject item = new JSONObject(httpGet("https://hacker-news.firebaseio.com/v0/item/" + id + ".json"));
                final int idx = i;
                final String title = item.optString("title", "(untitled)");
                final String url = item.optString("url", "https://news.ycombinator.com/item?id=" + id);
                final String meta = item.optInt("score", 0) + " points · " + item.optInt("descendants", 0) + " comments";
                runOnUiThread(() -> {
                    newsTitle[idx].setText(title);
                    newsMeta[idx].setText(meta);
                    newsUrl[idx] = url;
                });
            }
        } catch (Exception e) {
            runOnUiThread(() -> {
                for (int i = 0; i < 3; i++) newsTitle[i].setText("Unavailable");
            });
        }
    }

    private String httpGet(String address) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }

    private String stamp() {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
    }

    // WMO weather codes used by Open-Meteo, shortened to readable English labels.
    private static String weatherLabel(int c) {
        if (c == 0) return "Clear sky";
        if (c <= 2) return "Partly cloudy";
        if (c == 3) return "Overcast";
        if (c == 45 || c == 48) return "Fog";
        if (c >= 51 && c <= 57) return "Drizzle";
        if (c >= 61 && c <= 67) return "Rain";
        if (c >= 71 && c <= 77) return "Snow";
        if (c >= 80 && c <= 82) return "Rain showers";
        if (c == 85 || c == 86) return "Snow showers";
        if (c >= 95) return "Thunderstorm";
        return "Unknown";
    }

    private void setQuote(int i, double price, double change) {
        quotePrice[i].setText(String.format(Locale.US, "%,.2f", price));
        quoteChange[i].setText(String.format(Locale.US, "%+.2f %%", change));
        quoteChange[i].setTextColor(change >= 0 ? CREAM : RED);
    }

    private void setQuoteError(int i) {
        quotePrice[i].setText("—");
        quoteChange[i].setText("unavailable");
        quoteChange[i].setTextColor(MUTED);
    }

    // ----- Actions for tiles -----

    private void openUrl(String url) {
        if (url == null) { toast("Still loading"); return; }
        startSafely(new Intent(Intent.ACTION_VIEW, Uri.parse(url)), "No browser found");
    }

    private void openMusicApp() {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_APP_MUSIC);
        startSafely(i, "No music app installed");
    }

    private void startSafely(Intent intent, String missingMsg) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            toast(missingMsg);
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ----- UI helpers -----

    // Sharp-cornered box with a thin outline, the basic tile of the mosaic.
    private GradientDrawable box(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke(dp(1), stroke);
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

    // A horizontal row of tiles that is added to the page.
    private LinearLayout hRow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    // A vertical column placed inside a row; it shares the row width equally.
    private LinearLayout column(LinearLayout row) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        row.addView(c, new LinearLayout.LayoutParams(0, -2, 1f));
        return c;
    }

    // One tile. heightDp <= 0 means wrap the content. Tiles in a row share its width equally.
    private LinearLayout tile(LinearLayout parent, int heightDp) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.setBackground(box(PANEL, EDGE));
        int h = heightDp <= 0 ? -2 : dp(heightDp);
        boolean inRow = parent.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams lp = inRow
            ? new LinearLayout.LayoutParams(0, h, 1f)
            : new LinearLayout.LayoutParams(-1, h);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        parent.addView(t, lp);
        return t;
    }

    // Original halftone sunset drawn with dots: a bright sun disc on the horizon, dark ground.
    private class HalftoneView extends View {
        HalftoneView() { super(HomeActivity.this); }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            canvas.drawColor(PANEL);
            float horizon = h * 0.6f;
            float cx = w * 0.5f, cy = horizon;
            float sunR = Math.min(w, h) * 0.24f;
            float step = dp(5);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(CREAM);
            for (float y = step / 2; y < h; y += step) {
                for (float x = step / 2; x < w; x += step) {
                    float dx = x - cx, dy = y - cy;
                    float brightness;
                    if (y > horizon) brightness = 0.12f;                       // ground
                    else if (dx * dx + dy * dy < sunR * sunR) brightness = 1f; // sun disc
                    else brightness = 0.08f + 0.35f * (y / horizon);           // sky, lighter near the horizon
                    float r = step / 2f * brightness;
                    if (r >= 0.5f) canvas.drawCircle(x, y, r, p);
                }
            }
        }
    }

    // Cream record with grooves and a red label.
    private class RecordView extends View {
        RecordView() { super(HomeActivity.this); }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(cx, cy);
            if (r <= 0) return;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.FILL);
            p.setColor(CREAM);
            canvas.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1));
            p.setColor(MUTED);
            for (int i = 1; i <= 4; i++) canvas.drawCircle(cx, cy, r * (1f - 0.14f * i), p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(RED);
            canvas.drawCircle(cx, cy, r * 0.16f, p);
        }
    }

    private void buildHome() {
        // Header
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView brand = text("NOIRDECK  /  001", 12, CREAM, true);
        brand.setLetterSpacing(.16f);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(text("●  SYSTEM ONLINE", 10, RED, true));
        root.addView(top);
        gap(20);

        // Clock
        timeView = text("", 58, CREAM, true);
        root.addView(timeView);
        dateView = text("", 11, MUTED, true);
        root.addView(dateView);
        updateClock();
        gap(14);

        // Row 1: halftone tile (tap = refresh everything) on the left, weather and status on the right
        LinearLayout row1 = hRow();
        LinearLayout leftCol = column(row1);
        LinearLayout art = tile(leftCol, 194);
        art.setPadding(dp(1), dp(1), dp(1), dp(1));
        art.addView(new HalftoneView(), new LinearLayout.LayoutParams(-1, -1));
        art.setOnClickListener(v -> refreshAll());

        LinearLayout rightCol = column(row1);
        LinearLayout weather = tile(rightCol, 114);
        weather.addView(heading("LOCAL CONDITIONS"));
        weatherTemp = text("—", 30, CREAM, true);
        weather.addView(weatherTemp);
        weatherDesc = text("Loading…", 11, CREAM, false);
        weather.addView(weatherDesc);
        weatherTime = text("Tap to refresh", 8, MUTED, false);
        weather.addView(weatherTime);
        weather.setOnClickListener(v -> net.execute(this::loadWeather));

        LinearLayout status = tile(rightCol, 74);
        status.addView(heading("QUICK STATUS"));
        statusBattery = text("—", 14, CREAM, true);
        status.addView(statusBattery);
        statusNet = text("", 9, MUTED, false);
        status.addView(statusNet);
        status.setOnClickListener(v -> startSafely(new Intent(Settings.ACTION_SETTINGS), "Settings not available"));

        // Row 2: record player (opens music app) and market watch (tap = refresh prices)
        LinearLayout row2 = hRow();
        LinearLayout vinyl = tile(row2, 194);
        vinyl.addView(heading("NOW PLAYING"));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(96), dp(96));
        rp.gravity = Gravity.CENTER_HORIZONTAL;
        rp.topMargin = dp(8);
        vinyl.addView(new RecordView(), rp);
        vinyl.addView(text("Tap to open music app", 10, MUTED, false));
        vinyl.setOnClickListener(v -> openMusicApp());

        LinearLayout markets = tile(row2, 194);
        markets.addView(heading("MARKET WATCH"));
        marketLine(markets, "BTC / USD", 0);
        marketLine(markets, "ETH / USD", 1);
        marketLine(markets, "S&P 500", 2);
        marketStamp = text("Tap to refresh", 8, MUTED, false);
        markets.addView(marketStamp);
        markets.setOnClickListener(v -> {
            net.execute(this::loadCrypto);
            net.execute(this::loadIndex);
        });

        // Full-width news list: tap a headline to open it, tap the empty area to refresh
        LinearLayout news = tile(root, 0);
        news.addView(heading("SIGNAL / TECHNOLOGY  ·  HACKER NEWS"));
        for (int i = 0; i < 3; i++) news.addView(newsItem(i));
        news.addView(text("Tap a headline to read it", 8, MUTED, false));
        news.setOnClickListener(v -> net.execute(this::loadNews));

        // App index button
        TextView appIndex = text("OPEN APP INDEX     ↗", 10, CREAM, true);
        appIndex.setLetterSpacing(.16f);
        appIndex.setGravity(Gravity.CENTER);
        appIndex.setPadding(dp(2), dp(16), dp(2), dp(16));
        appIndex.setBackground(box(BG, CREAM));
        appIndex.setOnClickListener(v -> showApps());
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
        ap.topMargin = dp(10);
        root.addView(appIndex, ap);
        root.addView(text("NOIRDECK  •  PERSONAL HOME SYSTEM", 9, MUTED, true));

        built = true;
        refreshAll();
    }

    private LinearLayout newsItem(int i) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(6), 0, dp(6));
        newsTitle[i] = text("Loading…", 12, CREAM, false);
        newsTitle[i].setMaxLines(2);
        newsTitle[i].setEllipsize(TextUtils.TruncateAt.END);
        newsMeta[i] = text("", 9, MUTED, false);
        r.addView(newsTitle[i]);
        r.addView(newsMeta[i]);
        r.setOnClickListener(v -> openUrl(newsUrl[i]));
        return r;
    }

    private void marketLine(LinearLayout p, String name, int i) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(3), 0, dp(3));
        r.addView(text(name, 11, CREAM, true), new LinearLayout.LayoutParams(0, -2, 1));
        quotePrice[i] = text("—", 14, CREAM, true);
        r.addView(quotePrice[i]);
        p.addView(r);
        quoteChange[i] = text("loading…", 8, MUTED, false);
        p.addView(quoteChange[i]);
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
        startSafely(in, "App cannot be opened");
    }
}
