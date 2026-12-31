package nl.wouterbrozius.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.WindowInsets;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;

/** The home screen: your pages in a loop, and the list of all apps over them. */
public class HomeActivity extends Activity implements LoopPager.Listener {
    static final int ASK_ROLE = 1, BIND_WIDGET = 2, SET_UP_WIDGET = 3, ASK_CALENDAR = 4, PICK_FILE = 5;

    private LoopPager pager;
    private Dots dots;
    private Pages pages;
    private Apps apps;
    private Widgets widgets;
    private Notes notes;
    private final List<HomePage> homePages = new ArrayList<>();
    // Not there if you removed the page.
    private CalendarPage calendarPage;
    private TodoPage todoPage;
    private ChatPage chatPage;
    private Drawer drawer;
    private boolean resumed;
    private ValueCallback<Uri[]> picking;
    private boolean inFront; // also while the screen is off

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!busy()) Updater.install(HomeActivity.this, false);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Theme.apply(this);
        pages = new Pages(this);
        apps = new Apps(this, pages, this::appsChanged);
        widgets = new Widgets(this, () -> { if (calendarPage != null) calendarPage.refresh(); });
        notes = new Notes(this, () -> { if (todoPage != null) todoPage.refresh(); });
        pager = new LoopPager(this);
        for (Pages.Page page : pages.all()) {
            switch (page.id()) {
                case Pages.CALENDAR -> pager.addView(calendarPage = new CalendarPage(this, widgets));
                case Pages.TODO -> pager.addView(todoPage = new TodoPage(this, notes));
                case Pages.CLAUDE -> pager.addView(chatPage = new ChatPage(this, widgets));
                default -> {
                    HomePage view = new HomePage(this, apps, widgets, page);
                    homePages.add(view);
                    pager.addView(view);
                }
            }
        }
        dots = new Dots(this, pager.getChildCount());
        pager.setListener(this);
        drawer = new Drawer(this, apps);

        FrameLayout root = new FrameLayout(this);
        root.addView(pager);
        root.addView(dots, new FrameLayout.LayoutParams(-1, Ui.dp(this, 20), Gravity.BOTTOM));
        root.addView(drawer);
        // Stay clear of the status bar, the navigation bar, the camera and the keyboard.
        root.setOnApplyWindowInsetsListener((v, all) -> {
            Insets in = all.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(in.left, in.top, in.right, in.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(root);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        Updater.attach(this);
        Updater.changed = this::refreshHome;
        String page = state != null ? state.getString("page") : getIntent().getStringExtra("page");
        pager.go(index(page), false);
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(screenOff);
        Updater.attach(null);
        Updater.changed = () -> {};
        if (calendarPage != null) calendarPage.close();
        if (chatPage != null) chatPage.close();
        apps.close();
        super.onDestroy();
    }

    @Override
    protected void onStart() {
        super.onStart();
        widgets.start();
        refreshHome();
        if (calendarPage != null) calendarPage.refresh();
        if (todoPage != null) {
            notes.refresh(60_000);
            todoPage.refresh();
        }
        if (chatPage != null) chatPage.setInView(pager.getChildAt(pager.page()) == chatPage);
        Updater.check(this, false, null);
    }

    @Override
    protected void onStop() {
        widgets.stop();
        if (todoPage != null) todoPage.settle();
        if (chatPage != null) chatPage.setInView(false);
        inFront = !getSystemService(PowerManager.class).isInteractive();
        // An app was opened from the drawer: next time, start from the home screen again.
        drawer.close(false);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Updater.resume(this);
        resumed = inFront = true;
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    /** The home button. While already here, it goes back to the home page. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.hasExtra("page")) {
            notes.refresh(0);
            pager.go(index(intent.getStringExtra("page")), false);
        } else if (Intent.ACTION_MAIN.equals(intent.getAction())) {
            // Android pauses the screen for a moment to deliver this; hasWindowFocus tells whether it was in front.
            boolean here = resumed || hasWindowFocus();
            Ui.hideKeyboard(pager);
            if (drawer.isOpen()) drawer.close(here);
            else if (here) pager.go(index(Pages.HOME), true);
        }
    }

    @SuppressWarnings("deprecation") // see enableOnBackInvokedCallback in the manifest
    @Override
    public void onBackPressed() {
        if (drawer.isOpen()) drawer.close(true);
        else if (chatPage == null || pager.getChildAt(pager.page()) != chatPage || !chatPage.back()) pager.go(index(Pages.HOME), true);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == BIND_WIDGET || request == SET_UP_WIDGET) widgets.onResult(request, result);
        if (request == PICK_FILE && picking != null) {
            picking.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            picking = null;
        }
        refreshHome();
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        if (calendarPage != null) calendarPage.refresh();
    }

    /** For attaching something in a chat on claude.ai. */
    boolean pickFile(Intent intent, ValueCallback<Uri[]> chosen) {
        if (picking != null) picking.onReceiveValue(null);
        picking = chosen;
        try {
            startActivityForResult(intent, PICK_FILE);
            return true;
        } catch (RuntimeException e) {
            picking = null;
            return false;
        }
    }

    private void refreshHome() { for (HomePage page : homePages) page.refresh(); }

    private void appsChanged() {
        refreshHome();
        if (drawer != null && drawer.isOpen()) drawer.refresh();
    }

    private boolean busy() { return chatPage != null && chatPage.busy(); }

    /** Building the screen again would lose an answer that Claude is still writing. */
    private boolean chatting() {
        if (busy()) Ui.say(this, R.string.chatting);
        return busy();
    }

    /** Other pages or colours. */
    void rebuild() { recreate(); }

    void forget(String page) {
        apps.forget(page);
        widgets.forget(page);
    }

    boolean inFront() { return inFront; }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("page", pager.page() < pages.all().size() ? pages.all().get(pager.page()).id() : Pages.HOME);
    }

    // ---------- Moving around ----------
    private int index(String page) { return Math.max(pages.index(pages.index(page) < 0 ? Pages.HOME : page), 0); }

    void goToCalendar() {
        if (calendarPage != null) pager.go(index(Pages.CALENDAR), true);
        else Ui.open(this, Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR));
    }

    void openDrawer() { drawer.open(); }

    @Override
    public void onPage(int page) {
        Ui.hideKeyboard(pager);
        if (chatPage != null) chatPage.setInView(pager.getChildAt(page) == chatPage);
        if (pager.getChildAt(page) == calendarPage) calendarPage.refresh();
        if (pager.getChildAt(page) == todoPage) notes.refresh(15_000);
    }

    @Override
    public void onMove(float position) { dots.move(position); }

    @Override
    public boolean onSwipeUp(int page) {
        if (!(pager.getChildAt(page) instanceof HomePage view) || view.canScrollVertically(1)) return false;
        openDrawer();
        return true;
    }

    /** Holding an empty spot. */
    void menu() {
        Pages.Page page = pages.all().get(pager.page());
        Ui.Menu menu = new Ui.Menu(this);
        if (page.apps()) menu.add(R.string.choose_favourites, () -> apps.chooseFavourites(this, page.id()));
        if (page.id().equals(Pages.HOME)) menu.add(R.string.add_clock, () -> ((HomePage) pager.getChildAt(pager.page())).addClock());
        menu.add(R.string.add_widget, () -> widgets.add(page.id()))
                .add(R.string.pages, () -> { if (!chatting()) pages.edit(this, false); })
                .add(R.string.colours, () -> { if (!chatting()) Theme.choose(this); })
                .add(R.string.hidden_apps, () -> apps.showHidden(this))
                .add(apps.grey() ? R.string.colour_icons : R.string.grey_icons, () -> apps.setGrey(!apps.grey()))
                .add(getString(R.string.check_updates, Updater.version(this)), () -> {
                    Ui.say(this, R.string.checking);
                    Updater.check(this, true, result -> {
                        switch (result) {
                            case UP_TO_DATE -> Ui.say(this, R.string.up_to_date);
                            case FAILED -> Ui.say(this, R.string.update_failed);
                            case READY -> Updater.install(this, true);
                        }
                    });
                }).show(getString(R.string.menu));
    }
}
