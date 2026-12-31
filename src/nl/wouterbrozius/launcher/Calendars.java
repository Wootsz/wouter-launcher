package nl.wouterbrozius.launcher;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.provider.CalendarContract;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Which calendars are on the calendar page, and their colours. */
final class Calendars {
    private record One(long id, String name, String account, int colour, boolean visible, boolean synced) {}

    /**
     * Google keeps the colours from before 2017 in the calendar, and shows newer ones in its app and
     * on its site. First the 24 for calendars, then the 11 for events.
     */
    private static final Map<Integer, Integer> NEWER = Map.ofEntries(
            to(0xac725e, 0x795548), to(0xd06b64, 0xe67c73), to(0xf83a22, 0xd50000), to(0xfa573c, 0xf4511e),
            to(0xff7537, 0xef6c00), to(0xffad46, 0xf09300), to(0x42d692, 0x009688), to(0x16a765, 0x0b8043),
            to(0x7bd148, 0x7cb342), to(0xb3dc6c, 0xc0ca33), to(0xfbe983, 0xe4c441), to(0xfad165, 0xf6bf26),
            to(0x92e1c0, 0x33b679), to(0x9fe1e7, 0x039be5), to(0x9fc6e7, 0x4285f4), to(0x4986e7, 0x3f51b5),
            to(0x9a9cff, 0x7986cb), to(0xb99aff, 0xb39ddb), to(0xc2c2c2, 0x616161), to(0xcabdbf, 0xa79b8e),
            to(0xcca6ac, 0xad1457), to(0xf691b2, 0xd81b60), to(0xcd74e6, 0x8e24aa), to(0xa47ae2, 0x9e69af),
            to(0xa4bdfc, 0x7986cb), to(0x7ae7bf, 0x33b679), to(0xdbadff, 0x8e24aa), to(0xff887c, 0xe67c73),
            to(0xfbd75b, 0xf6bf26), to(0xffb878, 0xf4511e), to(0x46d6db, 0x039be5), to(0xe1e1e1, 0x616161),
            to(0x5484ed, 0x3f51b5), to(0x51b749, 0x0b8043), to(0xdc2127, 0xd50000));

    private static Map.Entry<Integer, Integer> to(int old, int now) { return Map.entry(old, now); }

    /** The colour as Google Calendar shows it. A colour someone picked themselves stays as it is. */
    static int colour(int stored) {
        int rgb = stored & 0xffffff;
        return NEWER.getOrDefault(rgb, rgb) | 0xff000000;
    }

    private static SharedPreferences store(Context c) { return c.getSharedPreferences("calendars", Context.MODE_PRIVATE); }

    private static List<One> all(Context c) {
        List<One> all = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI, new String[] {
                CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.CALENDAR_COLOR, CalendarContract.Calendars.VISIBLE, CalendarContract.Calendars.SYNC_EVENTS }, null, null, null)) {
            while (q != null && q.moveToNext()) {
                String name = q.getString(1), account = q.getString(2);
                all.add(new One(q.getLong(0), name == null ? "" : name, account == null ? "" : account, colour(q.getInt(3)), q.getInt(4) == 1, q.getInt(5) == 1));
            }
        } catch (RuntimeException e) {
            // No calendar on this phone, or permission just withdrawn.
        }
        return all;
    }

    /** Your own choice, or else what is on in Google Calendar on this phone. */
    private static boolean on(SharedPreferences store, One one) { return store.getBoolean(String.valueOf(one.id), one.visible); }

    /** The ids of the calendars to show. */
    static Set<Long> shown(Context c) {
        SharedPreferences store = store(c);
        Set<Long> ids = new HashSet<>();
        for (One one : all(c)) if (on(store, one)) ids.add(one.id);
        return ids;
    }

    static void choose(HomeActivity home, Runnable changed) {
        Ui.disk.execute(() -> {
            List<One> all = all(home);
            Collator order = Collator.getInstance();
            all.sort((a, b) -> !a.account.equals(b.account) ? order.compare(a.account, b.account) : order.compare(a.name, b.name));
            Ui.main.post(() -> { if (!home.isDestroyed()) show(home, all, changed); });
        });
    }

    private static void show(HomeActivity home, List<One> all, Runnable changed) {
        AlertDialog.Builder builder = Theme.dialog(home).setTitle(R.string.calendars).setPositiveButton(R.string.done, null);
        Context c = builder.getContext();
        SharedPreferences store = store(home);
        LinearLayout list = Ui.column(c);
        int side = Ui.dp(c, 24);
        list.setPadding(side, Ui.dp(c, 4), side, 0);
        if (all.isEmpty()) list.addView(Ui.text(c, c.getString(R.string.no_calendars), 16, Theme.soft));
        String account = null;
        for (One one : all) {
            if (!one.account.equals(account)) {
                account = one.account;
                TextView head = Ui.text(c, account, 14, Theme.soft);
                head.setPadding(0, Ui.dp(c, 12), 0, Ui.dp(c, 4));
                list.addView(head);
            }
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.dp(c, 52));
            row.setBackground(Theme.press(c));
            TextView box = Ui.text(c, "", 15, Color.WHITE);
            box.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24));
            place.rightMargin = Ui.dp(c, 16);
            row.addView(box, place);
            LinearLayout words = Ui.column(c);
            words.addView(Ui.text(c, one.name, 17, Theme.ink));
            // Android has no events of these, so ticking it here is not enough.
            if (!one.synced) words.addView(Ui.text(c, c.getString(R.string.not_synced), 13, Theme.soft));
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            tick(box, row, one, on(store, one));
            row.setOnClickListener(v -> {
                boolean now = !on(store, one);
                store.edit().putBoolean(String.valueOf(one.id), now).apply();
                tick(box, row, one, now);
            });
            list.addView(row);
        }
        ScrollView scroll = new ScrollView(c);
        scroll.addView(list);
        builder.setView(scroll).setOnDismissListener(d -> changed.run()).show();
    }

    private static void tick(TextView box, LinearLayout row, One one, boolean on) {
        box.setBackground(Theme.check(box.getContext(), one.colour, on));
        box.setText(on ? "✓" : "");
        // White or black, whichever is clearer on this colour.
        box.setTextColor(Color.luminance(one.colour) > 0.4f ? Color.BLACK : Color.WHITE);
        row.setSelected(on);
        row.setStateDescription(on ? "✓" : "");
    }

    private Calendars() {}
}
