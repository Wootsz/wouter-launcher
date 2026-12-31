package nl.wouterbrozius.launcher;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.UserManager;
import android.util.SizeF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Widgets of other apps, below each other on a page. Pages go by their id, see Pages. */
final class Widgets {
    private static final int STEP = 40, LOWEST = 60, HIGHEST = 800; // heights, in dp

    private final Activity activity;
    private final AppWidgetManager manager;
    private final AppWidgetHost host;
    private final SharedPreferences store;
    private final Runnable changed;
    private final Map<String, LinearLayout> columns = new HashMap<>();

    // The widget that is being added: Android may first ask for permission or show its settings.
    private int adding = AppWidgetManager.INVALID_APPWIDGET_ID;
    private String addingTo;

    Widgets(Activity activity, Runnable changed) {
        this.activity = activity;
        this.changed = changed;
        manager = AppWidgetManager.getInstance(activity);
        host = new AppWidgetHost(activity.getApplicationContext(), 1);
        store = activity.getSharedPreferences("widgets", Activity.MODE_PRIVATE);
    }

    void start() {
        try {
            host.startListening();
        } catch (RuntimeException e) {
            // Too much waiting at once; the widgets still update from now on.
        }
    }

    void stop() {
        try {
            host.stopListening();
        } catch (RuntimeException e) {
            // Wasn't listening.
        }
    }

    boolean any(String page) { return saved(page).length() > 0; }

    LinearLayout column(String page) {
        LinearLayout column = Ui.column(activity);
        columns.put(page, column);
        draw(page);
        return column;
    }

    private JSONArray saved(String page) {
        try {
            return new JSONArray(store.getString(page, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private void save(String page, JSONArray widgets) {
        store.edit().putString(page, widgets.toString()).apply();
        draw(page);
        changed.run();
    }

    private void draw(String page) {
        LinearLayout column = columns.get(page);
        if (column == null) return;
        column.removeAllViews();
        JSONArray widgets = saved(page);
        for (int i = 0; i < widgets.length(); i++) {
            JSONObject w = widgets.optJSONObject(i);
            int id = w.optInt("id"), height = w.optInt("height");
            AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
            if (info == null) continue; // its app is gone, or being updated
            AppWidgetHostView view = host.createView(activity.getApplicationContext(), id, info);
            view.setPadding(0, 0, 0, 0);
            Holder holder = new Holder(page, id);
            holder.addView(view, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, Ui.dp(activity, height));
            size.bottomMargin = Ui.dp(activity, 16);
            column.addView(holder, size);
            holder.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l == or - ol && b - t == ob - ot) return;
                float density = activity.getResources().getDisplayMetrics().density;
                view.updateAppWidgetSize(new Bundle(), List.of(new SizeF((r - l) / density, (b - t) / density)));
            });
        }
    }

    /** Holding a widget shows its menu; everything else goes to the widget itself. */
    private final class Holder extends FrameLayout {
        private final Runnable held;
        private float x, y;
        private boolean holding;

        Holder(String page, int id) {
            super(activity);
            held = () -> {
                holding = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                new Ui.Menu(activity)
                        .add(R.string.taller, () -> resize(page, id, STEP))
                        .add(R.string.shorter, () -> resize(page, id, -STEP))
                        .add(R.string.remove_widget, () -> remove(page, id)).show(null);
            };
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    holding = false;
                    x = e.getX();
                    y = e.getY();
                    postDelayed(held, ViewConfiguration.getLongPressTimeout());
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (Math.hypot(e.getX() - x, e.getY() - y) > ViewConfiguration.get(activity).getScaledTouchSlop()) removeCallbacks(held);
                }
                default -> removeCallbacks(held);
            }
            return holding;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            // Gets here if the widget doesn't react to touch at that spot.
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE && Math.hypot(e.getX() - x, e.getY() - y) > ViewConfiguration.get(activity).getScaledTouchSlop()
                    || e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) removeCallbacks(held);
            return true;
        }

        @Override
        protected void onDetachedFromWindow() {
            removeCallbacks(held);
            super.onDetachedFromWindow();
        }
    }

    private void resize(String page, int id, int by) {
        JSONArray widgets = saved(page);
        try {
            for (int i = 0; i < widgets.length(); i++) {
                JSONObject w = widgets.getJSONObject(i);
                if (w.getInt("id") == id) w.put("height", Math.max(LOWEST, Math.min(HIGHEST, w.getInt("height") + by)));
            }
        } catch (JSONException e) {
            return;
        }
        save(page, widgets);
    }

    private void remove(String page, int id) {
        JSONArray left = new JSONArray(), widgets = saved(page);
        for (int i = 0; i < widgets.length(); i++) if (widgets.optJSONObject(i).optInt("id") != id) left.put(widgets.optJSONObject(i));
        host.deleteAppWidgetId(id);
        save(page, left);
    }

    /** The page is gone. */
    void forget(String page) {
        JSONArray widgets = saved(page);
        for (int i = 0; i < widgets.length(); i++) host.deleteAppWidgetId(widgets.optJSONObject(i).optInt("id"));
        columns.remove(page);
        store.edit().remove(page).apply();
    }

    // ---------- Adding ----------
    void add(String page) {
        PackageManager packages = activity.getPackageManager();
        record Choice(String name, AppWidgetProviderInfo info) {}
        List<Choice> choices = new ArrayList<>();
        for (var user : activity.getSystemService(UserManager.class).getUserProfiles()) {
            for (AppWidgetProviderInfo info : manager.getInstalledProvidersForProfile(user)) {
                String app;
                try {
                    app = String.valueOf(packages.getApplicationLabel(packages.getApplicationInfo(info.provider.getPackageName(), 0)));
                } catch (PackageManager.NameNotFoundException e) {
                    app = info.provider.getPackageName();
                }
                String widget = info.loadLabel(packages);
                choices.add(new Choice(app.equals(widget) ? app : app + ": " + widget, info));
            }
        }
        choices.sort(Comparator.comparing(Choice::name, String.CASE_INSENSITIVE_ORDER));
        String[] names = choices.stream().map(Choice::name).toArray(String[]::new);
        Theme.dialog(activity).setTitle(R.string.add_widget)
                .setItems(names, (d, i) -> bind(page, choices.get(i).info())).show();
    }

    private void bind(String page, AppWidgetProviderInfo info) {
        adding = host.allocateAppWidgetId();
        addingTo = page;
        if (manager.bindAppWidgetIdIfAllowed(adding, info.getProfile(), info.provider, null)) {
            configure();
            return;
        }
        activity.startActivityForResult(new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, adding)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.getProfile()), HomeActivity.BIND_WIDGET);
    }

    private void configure() {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(adding);
        if (info == null) {
            cancel();
            Ui.say(activity, R.string.widget_failed);
            return;
        }
        int optional = AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE | AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL;
        if (info.configure == null || (info.widgetFeatures & optional) == optional) {
            finish(info);
            return;
        }
        try {
            host.startAppWidgetConfigureActivityForResult(activity, adding, 0, HomeActivity.SET_UP_WIDGET, null);
        } catch (RuntimeException e) {
            finish(info); // its settings can't be opened; most widgets work without
        }
    }

    private void finish(AppWidgetProviderInfo info) {
        float density = activity.getResources().getDisplayMetrics().density;
        try {
            int height = Math.max(LOWEST, Math.min(HIGHEST, Math.round(info.minHeight / density)));
            save(addingTo, saved(addingTo).put(new JSONObject().put("id", adding).put("height", height)));
        } catch (JSONException e) {
            cancel();
        }
        adding = AppWidgetManager.INVALID_APPWIDGET_ID;
    }

    private void cancel() {
        host.deleteAppWidgetId(adding);
        adding = AppWidgetManager.INVALID_APPWIDGET_ID;
    }

    void onResult(int request, int result) {
        if (adding == AppWidgetManager.INVALID_APPWIDGET_ID) return;
        if (result != Activity.RESULT_OK) cancel();
        else if (request == HomeActivity.BIND_WIDGET) configure();
        else {
            AppWidgetProviderInfo info = manager.getAppWidgetInfo(adding);
            if (info == null) cancel();
            else finish(info);
        }
    }
}
