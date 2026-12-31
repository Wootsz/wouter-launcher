package nl.wouterbrozius.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Which pages there are, and in what order. */
final class Pages {
    /** The home page is always there. The next three exist once at most; any other id is a page you added. */
    static final String HOME = "home", CALENDAR = "calendar", TODO = "todo", CLAUDE = "claude";

    record Page(String id, String name) {
        /** Has apps and widgets of your choice. */
        boolean apps() { return !id.equals(CALENDAR) && !id.equals(TODO) && !id.equals(CLAUDE); }
    }

    private final Context context;
    private final SharedPreferences store;
    private final List<Page> list = new ArrayList<>();

    Pages(Context context) {
        this.context = context;
        store = context.getSharedPreferences("pages", Context.MODE_PRIVATE);
        try {
            JSONArray saved = new JSONArray(store.getString("pages", "[]"));
            for (int i = 0; i < saved.length(); i++) list.add(new Page(saved.getJSONObject(i).getString("id"), saved.getJSONObject(i).optString("name")));
        } catch (JSONException e) {
            list.clear(); // never written by us; start over
        }
        if (index(HOME) < 0) {
            list.clear();
            for (String id : List.of(HOME, CALENDAR, TODO, CLAUDE)) list.add(new Page(id, ""));
        }
    }

    List<Page> all() { return list; }

    /** The pages with apps on them. */
    List<Page> withApps() { return list.stream().filter(Page::apps).toList(); }

    int index(String id) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(id)) return i;
        return -1;
    }

    String name(Page page) {
        return switch (page.id) {
            case HOME -> context.getString(R.string.home);
            case CALENDAR -> context.getString(R.string.calendar);
            case TODO -> context.getString(R.string.todo);
            case CLAUDE -> context.getString(R.string.claude);
            default -> page.name.isEmpty() ? context.getString(R.string.apps_page) : page.name;
        };
    }

    private void save() {
        JSONArray pages = new JSONArray();
        try {
            for (Page p : list) pages.put(new JSONObject().put("id", p.id).put("name", p.name));
        } catch (JSONException e) {
            return; // can't happen with text
        }
        store.edit().putString("pages", pages.toString()).apply();
    }

    // ---------- Changing ----------
    /** Every change is kept at once; the screen is built again when you are done. */
    void edit(HomeActivity home, boolean changed) {
        String[] names = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) names[i] = (i + 1) + ".  " + name(list.get(i));
        names[list.size()] = context.getString(R.string.add_page);
        Theme.dialog(home).setTitle(R.string.pages)
                .setItems(names, (d, i) -> { if (i < list.size()) change(home, i, changed); else add(home, changed); })
                .setPositiveButton(R.string.done, (d, w) -> { if (changed) home.rebuild(); })
                .setOnCancelListener(d -> { if (changed) home.rebuild(); }).show();
    }

    private void change(HomeActivity home, int i, boolean changed) {
        Page page = list.get(i);
        Ui.Menu menu = new Ui.Menu(home).onCancel(() -> edit(home, changed));
        if (i > 0) menu.add(R.string.earlier, () -> move(home, i, i - 1));
        if (i < list.size() - 1) menu.add(R.string.later, () -> move(home, i, i + 1));
        if (page.apps() && !page.id.equals(HOME)) {
            menu.add(R.string.rename, () -> Ui.ask(home, R.string.page_name, null, page.name, false, name -> {
                list.set(i, new Page(page.id, name));
                save();
                edit(home, true);
            }));
        }
        if (!page.id.equals(HOME)) menu.add(R.string.remove_page, () -> remove(home, page, changed));
        if (list.size() == 1) edit(home, changed); // only the home page, and nothing to change about it
        else menu.show(name(page));
    }

    private void move(HomeActivity home, int from, int to) {
        Collections.swap(list, from, to);
        save();
        edit(home, true);
    }

    private void remove(HomeActivity home, Page page, boolean changed) {
        Runnable remove = () -> {
            list.remove(page);
            save();
            if (page.apps()) home.forget(page.id);
            edit(home, true);
        };
        if (!page.apps()) {
            remove.run(); // comes back just as it was with "Add a page"
            return;
        }
        Theme.dialog(home).setTitle(name(page)).setMessage(R.string.remove_page_help)
                .setPositiveButton(R.string.remove, (d, w) -> remove.run())
                .setNegativeButton(R.string.cancel, (d, w) -> d.cancel())
                .setOnCancelListener(d -> edit(home, changed)).show();
    }

    private void add(HomeActivity home, boolean changed) {
        Ui.Menu menu = new Ui.Menu(home).onCancel(() -> edit(home, changed));
        menu.add(R.string.apps_page, () -> Ui.ask(home, R.string.page_name, context.getString(R.string.page_name_help), "", false, name -> {
            int number = store.getInt("next", 1); // never used twice
            store.edit().putInt("next", number + 1).apply();
            added(home, new Page("page-" + number, name));
        }));
        for (String id : List.of(CALENDAR, TODO, CLAUDE)) {
            if (index(id) < 0) menu.add(name(new Page(id, "")), () -> added(home, new Page(id, "")));
        }
        menu.show(context.getString(R.string.add_page));
    }

    private void added(HomeActivity home, Page page) {
        list.add(page);
        save();
        edit(home, true);
    }
}
