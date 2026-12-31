package nl.wouterbrozius.launcher;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;

/** Receives the key for your lists and notes from the notes app. */
public class ConnectActivity extends Activity {
    private TextView text;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Theme.apply(this);
        LinearLayout page = Ui.column(this);
        page.setGravity(Gravity.CENTER);
        int space = Ui.dp(this, 32);
        page.setPadding(space, space, space, space);
        text = Ui.text(this, getString(R.string.connect_notes), 18, Theme.ink);
        page.addView(text);
        page.addView(Ui.button(this, getString(R.string.done), Theme.ink, () -> {
            startActivity(new Intent(this, HomeActivity.class).putExtra("page", Pages.TODO));
            finish();
        }));
        setContentView(page);
        if (state == null) connect(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        connect(intent);
    }

    private void connect(Intent intent) {
        Uri link = intent.getData();
        if (link == null || !"wouterlauncher".equals(link.getScheme()) || !link.isHierarchical()) return;
        String key = link.getQueryParameter("key");
        if (key == null || !key.matches("[0-9a-f]{64}")) return;
        text.setText(R.string.connecting);
        // Only keep a key that works, so a bad link can't disconnect the launcher.
        new Thread(() -> {
            boolean works = false;
            try {
                works = Notes.works(key) && Secret.set(this, Secret.NOTES, key);
            } catch (IOException e) {
                // Shown as "failed" below.
            }
            int message = works ? R.string.connected : R.string.connect_failed;
            runOnUiThread(() -> text.setText(message));
        }).start();
    }
}
