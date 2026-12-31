package nl.wouterbrozius.launcher;

import android.app.role.RoleManager;
import android.content.Intent;
import android.provider.AlarmClock;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A page with your widgets and apps. The home page itself also has the time and the way to all apps. */
final class HomePage extends ScrollView {
    private final HomeActivity home;
    private final Apps apps;
    private final String id;
    private final boolean main;
    private final LinearLayout list;
    private final Clocks clocks;
    private final TextView makeDefault, update, hint;
    private final int rowHeight, slop;
    private List<Apps.App> shown = new ArrayList<>();

    private View dragged;
    private boolean moved;
    private float dragFrom;
    private int fromIndex, toIndex;

    HomePage(HomeActivity home, Apps apps, Widgets widgets, Pages.Page which) {
        super(home);
        id = which.id();
        main = id.equals(Pages.HOME);
        this.home = home;
        this.apps = apps;
        slop = ViewConfiguration.get(home).getScaledTouchSlop();
        rowHeight = Ui.dp(home, 52);
        setFillViewport(true);
        setVerticalScrollBarEnabled(false);
        LinearLayout page = Ui.column(home);
        int side = Ui.dp(home, 24);
        page.setPadding(side, Ui.dp(home, main ? 40 : 24), side, Ui.dp(home, 32));
        page.setOnLongClickListener(v -> { home.menu(); return true; });

        TextClock time = clock("HH:mm", "h:mm", 56);
        time.setTypeface(android.graphics.Typeface.create("sans-serif-light", 0));
        time.setIncludeFontPadding(false);
        time.setOnClickListener(v -> Ui.open(home, new Intent(AlarmClock.ACTION_SHOW_ALARMS)));
        if (main) page.addView(time, new LinearLayout.LayoutParams(-2, -2));
        String day = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM");
        TextClock date = clock(day, day, 16);
        date.setTextColor(Theme.soft);
        date.setPadding(0, Ui.dp(home, 4), 0, Ui.dp(home, 10));
        date.setOnClickListener(v -> home.goToCalendar());
        if (main) page.addView(date, new LinearLayout.LayoutParams(-2, -2));
        clocks = main ? new Clocks(home) : null;
        if (main) {
            LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(-1, -2);
            below.bottomMargin = Ui.dp(home, 14);
            page.addView(clocks, below);
        }
        if (!main && !which.name().isEmpty()) {
            TextView title = Ui.title(home, which.name());
            title.setOnLongClickListener(v -> { home.menu(); return true; });
            page.addView(title);
        }

        makeDefault = Ui.button(home, home.getString(R.string.make_default), Theme.ink, () -> home.startActivityForResult(
                home.getSystemService(RoleManager.class).createRequestRoleIntent(RoleManager.ROLE_HOME), HomeActivity.ASK_ROLE));
        page.addView(makeDefault);
        update = Ui.button(home, "", Theme.ink, () -> Updater.install(home, true));
        page.addView(update);
        page.addView(widgets.column(id));
        list = Ui.column(home);
        page.addView(list);
        hint = Ui.text(home, home.getString(R.string.no_favourites), 16, Theme.soft);
        page.addView(hint);
        TextView all = Ui.button(home, home.getString(R.string.all_apps), Theme.soft, home::openDrawer);
        all.setMinHeight(rowHeight);
        all.setPadding(Ui.dp(home, 46), 0, 0, 0); // in line with the names above
        all.setGravity(Gravity.CENTER_VERTICAL);
        TextView choose = Ui.button(home, home.getString(R.string.choose_apps), Theme.soft, () -> apps.chooseFavourites(home, id));
        choose.setMinHeight(rowHeight);
        if (main) page.addView(Ui.head(home, all, choose));
        else page.addView(choose);
        addView(page, new LayoutParams(-1, -1));
        refresh();
    }

    private TextClock clock(String hours24, String hours12, float size) {
        TextClock v = new TextClock(home);
        v.setFormat24Hour(hours24);
        v.setFormat12Hour(hours12);
        v.setTextSize(size);
        v.setTextColor(Theme.ink);
        return v;
    }

    void addClock() { clocks.add(); }

    void refresh() {
        makeDefault.setVisibility(!main || home.getSystemService(RoleManager.class).isRoleHeld(RoleManager.ROLE_HOME) ? GONE : VISIBLE);
        int version = Updater.ready();
        update.setVisibility(main && version > 0 && Updater.needsTap(home) ? VISIBLE : GONE);
        update.setText(home.getString(R.string.update_ready, version));
        if (dragged != null) return;
        shown = apps.favourites(id);
        while (list.getChildCount() > shown.size()) list.removeViewAt(list.getChildCount() - 1);
        while (list.getChildCount() < shown.size()) list.addView(newRow(), new LinearLayout.LayoutParams(-1, rowHeight));
        for (int i = 0; i < shown.size(); i++) {
            list.getChildAt(i).setTranslationY(0);
            apps.fill(list.getChildAt(i), shown.get(i));
        }
        hint.setVisibility(apps.loaded() && shown.isEmpty() ? VISIBLE : GONE);
    }

    private View newRow() {
        View row = Apps.row(home);
        row.setOnClickListener(v -> apps.open(v, shown.get(list.indexOfChild(v))));
        // Hold and let go for the menu; hold and move to put it somewhere else.
        row.setOnLongClickListener(v -> {
            dragged = v;
            moved = false;
            fromIndex = toIndex = list.indexOfChild(v);
            requestDisallowInterceptTouchEvent(true);
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            v.animate().alpha(0.7f).setDuration(100);
            return true;
        });
        row.setOnTouchListener(this::drag);
        return row;
    }

    private boolean drag(View row, MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) dragFrom = e.getRawY();
        if (dragged != row) return false;
        float away = e.getRawY() - dragFrom;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE -> {
                if (Math.abs(away) > slop) moved = true;
                if (!moved) return true;
                row.setTranslationY(away);
                row.setElevation(1);
                int to = Math.max(0, Math.min(shown.size() - 1, fromIndex + Math.round(away / rowHeight)));
                if (to != toIndex) {
                    toIndex = to;
                    for (int i = 0; i < list.getChildCount(); i++) {
                        if (i == fromIndex) continue;
                        int shift = i > fromIndex && i <= to ? -rowHeight : i < fromIndex && i >= to ? rowHeight : 0;
                        list.getChildAt(i).animate().translationY(shift).setDuration(120);
                    }
                }
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragged = null;
                row.setPressed(false);
                row.setElevation(0);
                row.animate().cancel();
                row.setAlpha(1);
                for (int i = 0; i < list.getChildCount(); i++) list.getChildAt(i).animate().cancel();
                if (moved) {
                    List<Apps.App> order = new ArrayList<>(shown);
                    order.add(toIndex, order.remove(fromIndex));
                    apps.order(id, order);
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    apps.menu(home, shown.get(fromIndex));
                }
                refresh();
            }
            default -> { }
        }
        return true;
    }
}
