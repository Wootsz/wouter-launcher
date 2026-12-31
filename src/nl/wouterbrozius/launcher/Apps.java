package nl.wouterbrozius.launcher;

import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The apps on this phone, and what you changed about them: favourites, names, hidden. */
final class Apps {
    static final class App {
        String key, name, original, folded;
        LauncherActivityInfo info;
        Bitmap icon;
        boolean hidden;
    }

    private final Context context;
    private final LauncherApps service;
    private final SharedPreferences store;
    private final Runnable changed;
    private final Pages pages;
    private final Map<String, Bitmap> icons = new HashMap<>(); // only used on the disk thread
    private final int iconSize;
    private List<App> all = new ArrayList<>();

    private final LauncherApps.Callback callback = new LauncherApps.Callback() {
        @Override public void onPackageAdded(String name, UserHandle user) { reload(name); }
        @Override public void onPackageRemoved(String name, UserHandle user) { reload(name); }
        @Override public void onPackageChanged(String name, UserHandle user) { reload(name); }
        @Override public void onPackagesAvailable(String[] names, UserHandle user, boolean replacing) { reload(names); }
        @Override public void onPackagesUnavailable(String[] names, UserHandle user, boolean replacing) { reload(names); }
    };

    Apps(Context context, Pages pages, Runnable changed) {
        this.context = context;
        this.pages = pages;
        this.changed = changed;
        service = context.getSystemService(LauncherApps.class);
        store = context.getSharedPreferences("apps", Context.MODE_PRIVATE);
        iconSize = Ui.dp(context, 28);
        service.registerCallback(callback, Ui.main);
        reload();
    }

    void close() { service.unregisterCallback(callback); }

    // ---------- Reading ----------
    void reload(String... changedPackages) {
        Ui.disk.execute(() -> {
            UserManager users = context.getSystemService(UserManager.class);
            icons.keySet().removeIf(key -> Arrays.stream(changedPackages).anyMatch(p -> key.startsWith(p + "/")));
            JSONObject names = names();
            Set<String> hidden = store.getStringSet("hidden", Set.of());
            List<App> found = new ArrayList<>();
            for (UserHandle user : service.getProfiles()) {
                for (LauncherActivityInfo info : service.getActivityList(null, user)) {
                    if (info.getComponentName().getPackageName().equals(context.getPackageName())) continue;
                    App app = new App();
                    app.info = info;
                    app.key = info.getComponentName().flattenToString() + (user.equals(Process.myUserHandle()) ? "" : "#" + users.getSerialNumberForUser(user));
                    app.original = String.valueOf(info.getLabel());
                    app.name = names.optString(app.key, app.original);
                    app.folded = fold(app.name);
                    app.hidden = hidden.contains(app.key);
                    app.icon = icons.get(app.key);
                    found.add(app);
                }
            }
            Collator order = Collator.getInstance();
            found.sort((a, b) -> order.compare(a.name, b.name));
            Ui.main.post(() -> {
                all = found;
                if (!store.contains("favourites") && !found.isEmpty()) save("favourites", firstFavourites());
                changed.run();
                List<String> onPages = new ArrayList<>();
                for (Pages.Page page : pages.withApps()) onPages.addAll(favouriteKeys(page.id()));
                loadIcons(found, onPages);
            });
        });
    }

    /** The icons on your pages first; the rest follow while you are already looking. */
    private void loadIcons(List<App> apps, List<String> first) {
        List<App> queue = new ArrayList<>(apps);
        queue.removeIf(a -> a.icon != null);
        if (queue.isEmpty()) return;
        queue.sort((a, b) -> Boolean.compare(first.contains(b.key), first.contains(a.key)));
        for (int i = 0; i < queue.size(); i += 16) {
            List<App> some = queue.subList(i, Math.min(i + 16, queue.size()));
            Ui.disk.execute(() -> {
                Map<App, Bitmap> loaded = new HashMap<>();
                for (App app : some) {
                    try {
                        Drawable icon = app.info.getBadgedIcon(0);
                        Bitmap image = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888);
                        icon.setBounds(0, 0, iconSize, iconSize);
                        icon.draw(new Canvas(image));
                        icons.put(app.key, image);
                        loaded.put(app, image);
                    } catch (RuntimeException e) {
                        // An app with a broken icon still shows its name.
                    }
                }
                Ui.main.post(() -> {
                    loaded.forEach((app, image) -> app.icon = image);
                    changed.run();
                });
            });
        }
    }

    static String fold(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    /** Apps with a word that starts with the text first, then those with the text anywhere. */
    List<App> find(String text) {
        String wanted = fold(text.trim());
        List<App> starts = new ArrayList<>(), contains = new ArrayList<>();
        for (App app : all) {
            if (app.hidden) continue;
            if (wanted.isEmpty() || app.folded.startsWith(wanted) || app.folded.contains(" " + wanted)) starts.add(app);
            else if (app.folded.contains(wanted)) contains.add(app);
        }
        starts.addAll(contains);
        return starts;
    }

    List<App> favourites(String page) {
        Map<String, App> byKey = new HashMap<>();
        for (App app : all) byKey.put(app.key, app);
        List<App> found = new ArrayList<>();
        // An app that is being updated is gone for a moment; its place is kept.
        for (String key : favouriteKeys(page)) if (byKey.containsKey(key)) found.add(byKey.get(key));
        return found;
    }

    boolean loaded() { return !all.isEmpty(); }

    // ---------- Changing ----------
    private static String slot(String page) { return page.equals(Pages.HOME) ? "favourites" : "favourites-" + page; }

    private List<String> favouriteKeys(String page) {
        List<String> keys = new ArrayList<>();
        try {
            JSONArray saved = new JSONArray(store.getString(slot(page), "[]"));
            for (int i = 0; i < saved.length(); i++) keys.add(saved.getString(i));
        } catch (JSONException e) {
            // Never written by us; start over.
        }
        return keys;
    }

    private JSONObject names() {
        try {
            return new JSONObject(store.getString("names", "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private void save(String name, List<String> keys) {
        store.edit().putString(name, new JSONArray(keys).toString()).apply();
    }

    private List<String> firstFavourites() {
        List<String> keys = new ArrayList<>();
        for (Intent intent : List.of(new Intent(Intent.ACTION_DIAL), new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
                new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) {
            ComponentName found = intent.resolveActivity(context.getPackageManager());
            if (found == null) continue;
            for (App app : all) {
                if (app.info.getComponentName().getPackageName().equals(found.getPackageName()) && !keys.contains(app.key)) {
                    keys.add(app.key);
                    break;
                }
            }
        }
        return keys;
    }

    /** Puts the visible favourites in a new order; those that are gone for now stay in place at the end. */
    void order(String page, List<App> apps) {
        List<String> keys = new ArrayList<>();
        for (App app : apps) keys.add(app.key);
        for (String key : favouriteKeys(page)) if (!keys.contains(key)) keys.add(key);
        save(slot(page), keys);
    }

    private void favourite(String page, App app, boolean on) {
        List<String> keys = favouriteKeys(page);
        keys.remove(app.key);
        if (on) keys.add(app.key);
        save(slot(page), keys);
    }

    /** The page is gone. */
    void forget(String page) { store.edit().remove(slot(page)).apply(); }

    private void hide(App app, boolean on) {
        Set<String> hidden = new HashSet<>(store.getStringSet("hidden", Set.of()));
        if (on) hidden.add(app.key);
        else hidden.remove(app.key);
        store.edit().putStringSet("hidden", hidden).apply();
        app.hidden = on;
    }

    void rename(Context screen, App app) {
        Ui.ask(screen, R.string.rename, app.original, app.name, false, name -> {
            JSONObject names = names();
            try {
                if (name.isEmpty() || name.equals(app.original)) names.remove(app.key);
                else names.put(app.key, name);
            } catch (JSONException e) {
                return; // can't happen with text
            }
            store.edit().putString("names", names.toString()).apply();
            reload();
        });
    }

    // ---------- Screens ----------
    void open(View row, App app) {
        try {
            ActivityOptions options = ActivityOptions.makeClipRevealAnimation(row, 0, 0, row.getWidth(), row.getHeight());
            service.startMainActivity(app.info.getComponentName(), app.info.getUser(), null, options.toBundle());
        } catch (RuntimeException e) { // just uninstalled, or its work profile is off
            Ui.say(context, R.string.cannot_open);
        }
    }

    void menu(Context screen, App app) {
        boolean favourite = favouriteKeys(Pages.HOME).contains(app.key);
        Ui.Menu menu = new Ui.Menu(screen);
        if (pages.withApps().size() > 1) menu.add(R.string.show_on_pages, () -> choosePages(screen, app));
        else menu.add(favourite ? R.string.remove_favourite : R.string.add_favourite, () -> { favourite(Pages.HOME, app, !favourite); changed.run(); });
        menu.add(R.string.rename, () -> rename(screen, app))
                .add(app.hidden ? R.string.show : R.string.hide, () -> { hide(app, !app.hidden); changed.run(); })
                .add(R.string.app_info, () -> {
                    try {
                        service.startAppDetailsActivity(app.info.getComponentName(), app.info.getUser(), null, null);
                    } catch (RuntimeException e) {
                        Ui.say(context, R.string.cannot_open);
                    }
                });
        if ((app.info.getApplicationInfo().flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
            menu.add(R.string.uninstall, () -> Ui.open(screen, new Intent(Intent.ACTION_DELETE,
                    Uri.fromParts("package", app.info.getComponentName().getPackageName(), null)).putExtra(Intent.EXTRA_USER, app.info.getUser())));
        }
        menu.show(app.name);
    }

    private void choosePages(Context screen, App app) {
        List<Pages.Page> all = pages.withApps();
        CharSequence[] names = new CharSequence[all.size()];
        boolean[] on = new boolean[all.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = pages.name(all.get(i));
            on[i] = favouriteKeys(all.get(i).id()).contains(app.key);
        }
        Theme.dialog(screen).setTitle(app.name)
                .setMultiChoiceItems(names, on, (d, i, checked) -> favourite(all.get(i).id(), app, checked))
                .setPositiveButton(R.string.done, null).setOnDismissListener(d -> changed.run()).show();
    }

    void chooseFavourites(Context screen, String page) {
        List<String> keys = favouriteKeys(page);
        List<App> apps = new ArrayList<>(all);
        apps.removeIf(a -> a.hidden && !keys.contains(a.key));
        choose(screen, R.string.choose_favourites, apps, a -> keys.contains(a.key), (app, on) -> favourite(page, app, on));
    }

    void showHidden(Context screen) {
        List<App> apps = new ArrayList<>(all);
        apps.removeIf(a -> !a.hidden);
        if (apps.isEmpty()) Ui.say(screen, R.string.no_hidden);
        else choose(screen, R.string.hidden_help, apps, a -> a.hidden, this::hide);
    }

    private interface Change { void set(App app, boolean on); }

    private void choose(Context screen, int title, List<App> apps, java.util.function.Predicate<App> is, Change change) {
        AlertDialog.Builder builder = Theme.dialog(screen).setTitle(title).setPositiveButton(R.string.done, null).setOnDismissListener(d -> changed.run());
        Context c = builder.getContext();
        Set<String> on = new HashSet<>();
        for (App a : apps) if (is.test(a)) on.add(a.key);
        List<App> shown = new ArrayList<>(apps);
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View old, ViewGroup parent) {
                LinearLayout row = (LinearLayout) old;
                if (row == null) {
                    row = new LinearLayout(c);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setMinimumHeight(Ui.dp(c, 52));
                    row.setPadding(Ui.dp(c, 24), 0, Ui.dp(c, 24), 0);
                    TextView box = Ui.text(c, "", 15, Theme.paper);
                    box.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24));
                    place.rightMargin = Ui.dp(c, 16);
                    row.addView(box, place);
                    row.addView(Ui.text(c, "", 17, Theme.ink), new LinearLayout.LayoutParams(0, -2, 1));
                }
                App app = shown.get(i);
                boolean ticked = on.contains(app.key);
                TextView box = (TextView) row.getChildAt(0);
                box.setBackground(Theme.check(c, ticked ? Theme.ink : Theme.soft, ticked));
                box.setText(ticked ? "✓" : "");
                ((TextView) row.getChildAt(1)).setText(app.name);
                row.setStateDescription(ticked ? "✓" : "");
                return row;
            }
        };
        ListView list = new ListView(c);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, row, i, id) -> {
            App app = shown.get(i);
            boolean now = !on.remove(app.key);
            if (now) on.add(app.key);
            change.set(app, now);
            adapter.notifyDataSetChanged();
        });
        EditText search = Ui.search(c, R.string.search, typed -> {
            String wanted = fold(typed);
            shown.clear();
            for (App a : apps) if (a.folded.contains(wanted)) shown.add(a);
            adapter.notifyDataSetChanged();
            list.setSelection(0);
        });
        Ui.searchable(builder, search, list);
    }

    boolean grey() { return store.getBoolean("grey", false); }

    void setGrey(boolean on) {
        store.edit().putBoolean("grey", on).apply();
        changed.run();
    }

    private static final ColorMatrixColorFilter GREY;
    static {
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(0);
        GREY = new ColorMatrixColorFilter(matrix);
    }

    /** A small icon and a name, the same everywhere. */
    static LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(context, 52));
        row.setBackground(Theme.press(row.getContext()));
        ImageView icon = new ImageView(context);
        int size = Ui.dp(context, 28);
        row.addView(icon, new LinearLayout.LayoutParams(size, size));
        TextView name = Ui.text(context, "", 18, Theme.ink);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(Ui.dp(context, 18), 0, 0, 0);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    void fill(View row, App app) {
        LinearLayout parts = (LinearLayout) row;
        ImageView icon = (ImageView) parts.getChildAt(0);
        icon.setImageBitmap(app.icon);
        icon.setColorFilter(grey() ? GREY : null);
        ((TextView) parts.getChildAt(1)).setText(app.name);
    }
}
