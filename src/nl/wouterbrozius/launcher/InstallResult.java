package nl.wouterbrozius.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Hears from Android how installing an update went. */
public class InstallResult extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) { Updater.onResult(context, intent); }
}
