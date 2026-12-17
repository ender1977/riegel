package de.familie.riegel;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Startbildschirm: zeigt nur, was die Richtlinie gerade erlaubt. */
public class HomeActivity extends Activity {

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, 30_000);
        }
    };
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(48), dp(16), dp(16));
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Color.rgb(24, 24, 28));
        sv.addView(root);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Engine.apply(this);
        Policy p = Engine.load(this);
        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        ActivityManager am = getSystemService(ActivityManager.class);
        boolean inLockTask = am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
        if (p.maintenance) {
            if (inLockTask) {
                try {
                    stopLockTask();
                } catch (Exception ignored) {
                }
            }
        } else if (!inLockTask && dpm.isLockTaskPermitted(getPackageName())) {
            startLockTask();
        }
        handler.removeCallbacks(refresh);
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refresh);
    }

    @Override
    public void onBackPressed() {
        // Startbildschirm: Zurück tut nichts.
    }

    private void render() {
        root.removeAllViews();
        Policy p = Engine.load(this);
        ZonedDateTime now = ZonedDateTime.now();

        if (p.maintenance) {
            root.addView(heading("Wartungsmodus – alle Sperren aufgehoben"));
            List<Policy.App> all = new ArrayList<>();
            for (String pkg : Engine.launchablePackages(this)) {
                if (pkg.equals(getPackageName())) continue;
                all.add(new Policy.App(pkg, label(pkg), new ArrayList<>()));
            }
            root.addView(grid(all, now, true));
            return;
        }

        List<Policy.App> open = new ArrayList<>();
        List<Policy.App> later = new ArrayList<>();
        for (Policy.App a : p.allowed) {
            if (!installed(a.pkg)) continue;
            if (a.activeAt(now)) open.add(a);
            else later.add(a);
        }
        if (open.isEmpty() && later.isEmpty()) {
            root.addView(heading("Keine Apps freigegeben"));
        }
        if (!open.isEmpty()) root.addView(grid(open, now, true));
        if (!later.isEmpty()) {
            root.addView(heading("Später"));
            root.addView(grid(later, now, false));
        }
    }

    private GridLayout grid(List<Policy.App> apps, ZonedDateTime now, boolean enabled) {
        GridLayout g = new GridLayout(this);
        g.setColumnCount(4);
        g.setPadding(0, dp(8), 0, dp(16));
        for (Policy.App a : apps) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(4), dp(8), dp(4), dp(8));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            cell.setLayoutParams(lp);

            ImageView icon = new ImageView(this);
            Drawable d = icon(a.pkg);
            if (d != null) icon.setImageDrawable(d);
            icon.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
            cell.addView(icon);

            TextView label = new TextView(this);
            label.setText(a.label);
            label.setTextColor(Color.WHITE);
            label.setTextSize(13);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            cell.addView(label);

            String hint = hint(a, now, enabled);
            if (hint != null) {
                TextView h = new TextView(this);
                h.setText(hint);
                h.setTextColor(Color.rgb(170, 170, 180));
                h.setTextSize(11);
                h.setGravity(Gravity.CENTER);
                cell.addView(h);
            }

            if (enabled) {
                cell.setOnClickListener(v -> launch(a.pkg));
            } else {
                cell.setAlpha(0.4f);
            }
            g.addView(cell);
        }
        return g;
    }

    /** "noch 12 min" für laufende Zeitfenster, "Mo 17:00" für kommende. */
    private static String hint(Policy.App a, ZonedDateTime now, boolean active) {
        if (a.windows.isEmpty()) return null;
        if (active) {
            ZonedDateTime end = a.nextBoundary(now);
            if (end == null) return null;
            long min = Math.max(1, ChronoUnit.MINUTES.between(now, end) + 1);
            return min > 60 ? "bis " + end.format(HM) : "noch " + min + " min";
        }
        ZonedDateTime start = a.nextStart(now);
        if (start == null) return null;
        String day = start.toLocalDate().equals(now.toLocalDate()) ? "ab"
                : new String[] {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"}[start.getDayOfWeek().getValue() - 1];
        return day + " " + start.format(HM);
    }

    private void launch(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            render();
        }
    }

    private boolean installed(String pkg) {
        try {
            getPackageManager().getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0));
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private String label(String pkg) {
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0));
            return String.valueOf(getPackageManager().getApplicationLabel(ai));
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private Drawable icon(String pkg) {
        try {
            return getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private TextView heading(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.rgb(200, 200, 210));
        t.setTextSize(15);
        t.setPadding(0, dp(8), 0, dp(4));
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
