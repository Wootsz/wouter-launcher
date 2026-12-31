package nl.wouterbrozius.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

/** In the version for Google Play, which does the updating itself. The other one is in updates/github. */
final class Updater {
    static Runnable changed = () -> {};

    enum Result { UP_TO_DATE, READY, FAILED }
    interface Done { void result(Result result); }

    static int version(Context c) {
        try {
            return (int) c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode();
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    /** Asked for by hand: show the page in Google Play, which has the button. */
    static void check(Context c, boolean now, Done done) {
        if (now) Ui.open(c, new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + c.getPackageName())),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + c.getPackageName())));
    }

    static int ready() { return 0; }
    static boolean needsTap(Context c) { return false; }
    static void attach(HomeActivity activity) {}
    static void install(Context c, boolean byTap) {}
    static void resume(Context c) {}

    private Updater() {}
}
