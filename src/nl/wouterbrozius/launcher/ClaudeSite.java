package nl.wouterbrozius.launcher;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.net.Uri;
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
    private static final String START = "https://claude.ai/new";

    private final HomeActivity home;
    private WebView web; // made on the first visit, as it takes a lot of memory

    ClaudeSite(HomeActivity home) {
        super(home);
        this.home = home;
    }

    /** Its page is in view. */
    void show() {
        if (web == null) make();
        web.onResume();
    }

    void pause() { if (web != null) web.onPause(); }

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
        String at = web == null ? null : web.getUrl(), path = at == null ? null : Uri.parse(at).getPath();
        return path != null && (path.startsWith("/login") || path.startsWith("/magic-link"));
    }

    /** Sign-in and help pages of Claude stay here; other links go to the browser. */
    private static boolean ours(Uri link) {
        String host = link.getHost();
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
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> chosen, FileChooserParams wanted) {
                return home.pickFile(wanted.createIntent(), chosen);
            }
        });
        addView(web, new LayoutParams(-1, -1));
        web.loadUrl(START);
    }
}
