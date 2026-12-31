package nl.wouterbrozius.launcher;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

/**
 * claude.ai itself, on a page of the launcher. You sign in there with your own account, as in any
 * browser; the launcher doesn't see or do anything with what is on it.
 */
final class ClaudeSite extends FrameLayout {
    private static final String START = Config.SITE + "new";

    private final HomeActivity home;
    private final SharedPreferences store;
    private WebView web; // made on the first visit, as it takes a lot of memory
    private boolean inView;
    private long lastGone;
    private boolean wasHidden;
    /**
     * Stops the scripts of the page. onPause doesn't do that, and Android doesn't freeze a home
     * screen as it does other apps: without this, the site keeps using the battery all day.
     */
    private final Runnable sleep = () -> { if (web != null) web.pauseTimers(); };

    ClaudeSite(HomeActivity home) {
        super(home);
        this.home = home;
        store = home.getSharedPreferences("chat", HomeActivity.MODE_PRIVATE);
    }

    /** Its page is in view. */
    void show() {
        inView = true;
        if (web == null) make();
        Ui.main.removeCallbacks(sleep);
        web.resumeTimers(); // for a new page too: this setting is for all pages of the app
        web.onResume();
        if (wasHidden) {
            // With the screen off, Android throws away what the page had drawn. Out of view, it isn't
            // drawn again, and then it stayed empty. Showing it anew makes it draw everything.
            wasHidden = false;
            WebView page = web;
            page.setVisibility(INVISIBLE);
            page.post(() -> page.setVisibility(VISIBLE));
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) wasHidden = true;
    }

    void pause() {
        inView = false;
        if (web == null) return;
        web.onPause();
        // Not at once: an answer that is coming in can finish, and a quick look elsewhere costs nothing.
        Ui.main.removeCallbacks(sleep);
        Ui.main.postDelayed(sleep, 30_000);
    }

    /**
     * Keeps the address of the conversation, to open that one again if Android had to stop the
     * page or the launcher. Only the address: what is in the conversation stays on claude.ai.
     */
    private void remember(String at) {
        if (at != null && at.startsWith(Config.SITE) && !signsIn(at)) store.edit().putString("at", at).apply();
    }

    void startOver() {
        show();
        web.loadUrl(START);
    }

    boolean back() {
        if (web == null || !web.canGoBack()) return false;
        web.goBack();
        return true;
    }

    void close() {
        Ui.main.removeCallbacks(sleep);
        if (web == null) return;
        removeAllViews();
        web.destroy();
        web = null;
    }

    /**
     * While you sign in, every touch on the site is for the site: it can ask you to drag a puzzle
     * piece, which would otherwise turn the page. Swiping over the name above still does.
     */
    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && signingIn()) getParent().requestDisallowInterceptTouchEvent(true);
        return false;
    }

    private boolean signingIn() {
        return web != null && web.getUrl() != null && signsIn(web.getUrl());
    }

    private static boolean signsIn(String at) {
        String path = Uri.parse(at).getPath();
        return path != null && path.matches("/(login|logout|magic-link|oauth|onboarding).*");
    }

    /** Sign-in and help pages of Claude stay here; other links go to the browser. */
    private static boolean ours(Uri link) {
        String host = link.getHost();
        if (link.toString().startsWith(Config.SITE)) return true;
        if (!"https".equals(link.getScheme()) || host == null) return false;
        for (String name : new String[] { "claude.ai", "claude.com", "anthropic.com" }) {
            if (host.equals(name) || host.endsWith("." + name)) return true;
        }
        return false;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void make() {
        // The site follows the theme of what it is shown in: light or dark.
        web = new WebView(new ContextThemeWrapper(home, Theme.light()
                ? android.R.style.Theme_DeviceDefault_Light_NoActionBar : android.R.style.Theme_DeviceDefault_NoActionBar));
        web.setBackgroundColor(Theme.paper);
        // Keep it as long as the launcher itself, also while another page or app is in front.
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri link = request.getUrl();
                if (!request.isForMainFrame() || ours(link)) return false;
                String host = String.valueOf(link.getHost());
                if (host.equals("accounts.google.com") || host.equals("appleid.apple.com")) {
                    // Google doesn't allow this inside apps, and signing in in the browser doesn't sign you in here.
                    Theme.dialog(home).setMessage(R.string.sign_in_email).setPositiveButton(android.R.string.ok, null).show();
                    return true;
                }
                String scheme = link.getScheme();
                if ("https".equals(scheme) || "http".equals(scheme) || "mailto".equals(scheme)) Ui.open(home, new Intent(Intent.ACTION_VIEW, link));
                return true;
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                close(); // Android needed the memory. Without this, the whole launcher would stop.
                // If you are looking at it, open it again; but not over and over, if the page itself is the problem.
                if (inView) {
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastGone > 20_000) post(() -> { if (inView) show(); });
                    lastGone = now;
                }
                return true;
            }

            /** Also called when the site changes the address without loading a page, as it does for a new conversation. */
            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean again) { remember(url); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> chosen, FileChooserParams wanted) {
                return home.pickFile(wanted.createIntent(), chosen);
            }
        });
        addView(web, new LayoutParams(-1, -1));
        web.loadUrl(store.getString("at", START));
    }
}
