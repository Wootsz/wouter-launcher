package nl.wouterbrozius.launcher;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Keeps the launcher up to date. It downloads a new version from GitHub in the background and
 * installs it when the screen goes off, so you never see it happen. Android itself refuses
 * anything that isn't signed with the same key as the installed version.
 */
final class Updater {
    private static final long CHECK_AGAIN = 10 * 60 * 1000;
    private static final ExecutorService net = Executors.newSingleThreadExecutor();

    private static long lastCheck;
    private static volatile int ready; // the downloaded version, or 0
    private static File file;
    private static boolean installing, tapped, asking;
    private static HomeActivity screen;
    static Runnable changed = () -> {};

    enum Result { UP_TO_DATE, READY, FAILED }
    interface Done { void result(Result result); }

    static int ready() { return ready; }

    /** Android wants the owner to allow this once. After that, updates go by themselves. */
    static boolean allowed(Context c) { return c.getPackageManager().canRequestPackageInstalls(); }

    /** Installing quietly didn't work for this version, so ask for a tap instead. */
    static boolean needsTap(Context c) { return !allowed(c) || failures(c) >= 3; }

    /** Android also says no if the last update was less than half a minute ago, so once is not enough to give up. */
    private static int failures(Context c) { return store(c).getInt("failed", 0) == ready ? store(c).getInt("failures", 0) : 0; }

    private static SharedPreferences store(Context c) { return c.getSharedPreferences("updates", Context.MODE_PRIVATE); }

    static int version(Context c) {
        try {
            return (int) c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode();
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    static void attach(HomeActivity activity) { screen = activity; }

    static void check(Context context, boolean now, Done done) {
        if (!now && System.currentTimeMillis() - lastCheck < CHECK_AGAIN) return;
        lastCheck = System.currentTimeMillis();
        Context app = context.getApplicationContext();
        net.execute(() -> {
            Result result;
            try {
                result = look(app);
            } catch (IOException | JSONException | NoSuchAlgorithmException e) {
                result = Result.FAILED;
            }
            Result found = result;
            Ui.main.post(() -> {
                changed.run();
                if (done != null) done.result(found);
            });
        });
    }

    private static Result look(Context app) throws IOException, JSONException, NoSuchAlgorithmException {
        JSONObject latest;
        try (InputStream in = open("version.json")) {
            latest = new JSONObject(Notes.read(in));
        }
        int version = latest.getInt("version");
        File dir = new File(app.getCacheDir(), "update");
        if (version <= version(app)) {
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) f.delete();
            return Result.UP_TO_DATE;
        }
        File apk = new File(dir, version + ".apk");
        String wanted = latest.getString("sha256");
        if (!apk.exists() || !wanted.equals(hash(apk))) {
            dir.mkdirs();
            try (InputStream in = open("launcher-" + version + ".apk"); OutputStream out = new FileOutputStream(apk)) {
                copy(in, out);
            }
            if (!wanted.equals(hash(apk))) {
                apk.delete();
                throw new IOException("Damaged download");
            }
        }
        file = apk;
        ready = version;
        return Result.READY;
    }

    private static InputStream open(String name) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(Config.UPDATES + name).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setUseCaches(false);
        if (c.getResponseCode() != 200) {
            c.disconnect();
            throw new IOException("Status " + c.getResponseCode());
        }
        return c.getInputStream();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[16384];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
    }

    private static String hash(File f) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    // ---------- Installing ----------
    /** byTap: the user asked, so Android may show its question. */
    static void install(Context context, boolean byTap) {
        if (ready == 0 || installing || !byTap && needsTap(context)) return;
        if (!allowed(context)) {
            asking = true;
            Ui.say(context, R.string.allow_updates);
            context.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.getPackageName())));
            return;
        }
        installing = true;
        tapped = byTap;
        Context app = context.getApplicationContext();
        boolean inFront = screen != null && screen.inFront();
        net.execute(() -> {
            store(app).edit().putBoolean("in-front", inFront).commit(); // before this app is stopped
            PackageInstaller installer = app.getPackageManager().getPackageInstaller();
            int id = -1;
            try {
                for (PackageInstaller.SessionInfo old : installer.getMySessions()) installer.abandonSession(old.getSessionId());
                PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(app.getPackageName());
                params.setSize(file.length());
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                id = installer.createSession(params);
                try (PackageInstaller.Session session = installer.openSession(id)) {
                    try (InputStream in = new FileInputStream(file); OutputStream out = session.openWrite("launcher", 0, file.length())) {
                        copy(in, out);
                        session.fsync(out);
                    }
                    session.commit(PendingIntent.getBroadcast(app, 0, new Intent(app, InstallResult.class),
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE).getIntentSender());
                }
            } catch (IOException | RuntimeException e) {
                if (id >= 0) installer.abandonSession(id);
                failed(app);
            }
        });
    }

    /** Back from the setting: carry on with the update that was tapped. */
    static void resume(Context context) {
        if (!asking) return;
        asking = false;
        if (allowed(context)) install(context, true);
    }

    static void onResult(Context context, Intent result) {
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_SUCCESS) {
            // This is the new version. Android may have put another home screen in front while it replaced this one.
            if (store(context).getBoolean("in-front", false)) {
                context.startActivity(new Intent(context, HomeActivity.class).setAction(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
            return;
        }
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && tapped && screen != null) {
            installing = false;
            Intent question = result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (question != null) screen.startActivity(question);
            return;
        }
        failed(context);
    }

    private static void failed(Context context) {
        installing = false;
        // After a tap it was the owner who said no; that says nothing about installing quietly.
        if (!tapped) store(context).edit().putInt("failures", failures(context) + 1).putInt("failed", ready).apply();
        Ui.main.post(changed);
    }

    private Updater() {}
}
