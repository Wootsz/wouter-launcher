package nl.wouterbrozius.launcher;

import android.Manifest;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Instances;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The coming 30 days from the calendars on this phone, such as Google Calendar; or widgets instead. */
final class CalendarPage extends LinearLayout {
    private static final int DAYS = 30;

    private record Event(long id, long begin, long end, boolean allDay, String title, LocalDate day, int colour) {}

    private final HomeActivity home;
    private final Widgets widgets;
    private final LinearLayout list;
    private final View choose;
    private boolean watching;
    private List<Event> shown;
    private LocalDate shownOn;

    private final ContentObserver observer = new ContentObserver(Ui.main) {
        @Override
        public void onChange(boolean self) {
            // A sync changes many things in a row; look once, when it's done.
            removeCallbacks(refresh);
            postDelayed(refresh, 700);
        }
    };
    private final Runnable refresh = this::refresh;

    CalendarPage(HomeActivity home, Widgets widgets) {
        super(home);
        this.home = home;
        this.widgets = widgets;
        setOrientation(VERTICAL);
        int side = Ui.dp(home, 24);
        setPadding(side, Ui.dp(home, 24), side, Ui.dp(home, 32));
        View title = Ui.title(home, R.string.calendar);
        title.setOnClickListener(v -> Ui.open(home, new Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon()
                .appendPath("time").appendPath(String.valueOf(System.currentTimeMillis())).build())));
        choose = Ui.button(home, home.getString(R.string.calendars), Theme.soft, () -> Calendars.choose(home, this::refresh));
        LinearLayout head = Ui.head(home, title, choose);
        TextView add = Ui.button(home, home.getString(R.string.new_event), Theme.soft,
                () -> Ui.open(home, new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)));
        add.setPadding(side, 0, 0, 0);
        head.addView(add);
        addView(head);
        LinearLayout inside = Ui.column(home);
        inside.addView(widgets.column(Pages.CALENDAR));
        list = Ui.column(home);
        inside.addView(list);
        inside.setOnLongClickListener(v -> { home.menu(); return true; });
        ScrollView scroll = new ScrollView(home);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scroll.addView(inside, new ScrollView.LayoutParams(-1, -1));
        addView(scroll, new LayoutParams(-1, 0, 1));
    }

    void refresh() {
        boolean replaced = widgets.any(Pages.CALENDAR);
        boolean allowed = home.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
        list.setVisibility(replaced ? GONE : VISIBLE);
        choose.setVisibility(replaced || !allowed ? GONE : VISIBLE);
        if (replaced) return;
        if (!allowed) {
            shown = null;
            list.removeAllViews();
            list.addView(Ui.button(home, home.getString(R.string.calendar_allow), Theme.ink,
                    () -> home.requestPermissions(new String[] { Manifest.permission.READ_CALENDAR }, HomeActivity.ASK_CALENDAR)));
            return;
        }
        if (!watching) {
            watching = true;
            home.getContentResolver().registerContentObserver(CalendarContract.CONTENT_URI, true, observer);
        }
        LocalDate today = LocalDate.now();
        Ui.disk.execute(() -> {
            List<Event> events = read(today);
            Ui.main.post(() -> draw(events, today));
        });
    }

    void close() {
        if (watching) home.getContentResolver().unregisterContentObserver(observer);
        removeCallbacks(refresh);
    }

    private List<Event> read(LocalDate today) {
        ZoneId zone = ZoneId.systemDefault();
        long now = System.currentTimeMillis();
        // A day extra on both sides: whole-day events are stored in UTC.
        Uri.Builder range = Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(range, today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli());
        ContentUris.appendId(range, today.plusDays(DAYS + 1).atStartOfDay(zone).toInstant().toEpochMilli());
        List<Event> events = new ArrayList<>();
        Set<Long> shown = Calendars.shown(home);
        try (Cursor c = home.getContentResolver().query(range.build(),
                new String[] { Instances.EVENT_ID, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.TITLE, Instances.DISPLAY_COLOR, Instances.CALENDAR_ID },
                "IFNULL(" + Instances.SELF_ATTENDEE_STATUS + ", 0) != " + CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED,
                null, null)) {
            while (c != null && c.moveToNext()) {
                if (!shown.contains(c.getLong(6))) continue;
                boolean allDay = c.getInt(3) == 1;
                long begin = c.getLong(1), end = c.getLong(2);
                ZoneId in = allDay ? ZoneOffset.UTC : zone;
                LocalDate first = Instant.ofEpochMilli(begin).atZone(in).toLocalDate();
                // The end itself doesn't count: a day ends at 0:00 the next day.
                LocalDate last = Instant.ofEpochMilli(Math.max(begin, end - 1)).atZone(in).toLocalDate();
                if (last.isBefore(today) || !allDay && end < now || first.isAfter(today.plusDays(DAYS))) continue;
                events.add(new Event(c.getLong(0), begin, end, allDay, c.getString(4), first.isBefore(today) ? today : first, Calendars.colour(c.getInt(5))));
            }
        } catch (RuntimeException e) {
            // No calendar on this phone, or permission just withdrawn.
        }
        events.sort((a, b) -> !a.day.equals(b.day) ? a.day.compareTo(b.day) : a.allDay != b.allDay ? (a.allDay ? -1 : 1) : Long.compare(a.begin, b.begin));
        return events;
    }

    private void draw(List<Event> events, LocalDate today) {
        if (events.equals(shown) && today.equals(shownOn)) return;
        shown = events;
        shownOn = today;
        list.removeAllViews();
        if (events.isEmpty()) list.addView(Ui.text(home, home.getString(R.string.calendar_empty), 16, Theme.soft));
        DateTimeFormatter dayName = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"));
        java.text.DateFormat clock = DateFormat.getTimeFormat(home);
        LocalDate day = null;
        for (Event e : events) {
            if (!e.day.equals(day)) {
                day = e.day;
                TextView head = Ui.text(home, day.equals(today) ? home.getString(R.string.today)
                        : day.equals(today.plusDays(1)) ? home.getString(R.string.tomorrow) : dayName.format(day), 14, Theme.soft);
                head.setPadding(0, Ui.dp(home, 16), 0, Ui.dp(home, 2));
                list.addView(head);
            }
            LinearLayout row = new LinearLayout(home);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.dp(home, 48));
            row.setBackground(Theme.press(row.getContext()));
            boolean earlier = !e.allDay && !DateUtils.isToday(e.begin) && e.day.equals(today);
            TextView time = Ui.text(home, e.allDay || earlier ? home.getString(R.string.all_day) : clock.format(new Date(e.begin)), 14, Theme.soft);
            row.addView(time, new LayoutParams(Ui.dp(home, 72), -2));
            View colour = new View(home);
            colour.setBackground(Theme.bar(home, e.colour));
            LayoutParams bar = new LayoutParams(Ui.dp(home, 4), Ui.dp(home, 28));
            bar.rightMargin = Ui.dp(home, 14);
            row.addView(colour, bar);
            String title = e.title == null || e.title.isEmpty() ? home.getString(R.string.no_title) : e.title;
            row.addView(Ui.text(home, title, 17, Theme.ink), new LayoutParams(0, -2, 1));
            row.setOnClickListener(v -> Ui.open(home, new Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id))
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end)));
            list.addView(row);
        }
    }
}
