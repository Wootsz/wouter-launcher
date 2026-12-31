package nl.wouterbrozius.launcher;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Small things that every page uses, so they all look the same. The colours are in Theme. */
final class Ui {
    static final Handler main = new Handler(Looper.getMainLooper());
    /** For files and queries. The network has its own threads, so that it can't hold these up. */
    static final ExecutorService disk = Executors.newSingleThreadExecutor();

    static int dp(Context c, float n) {
        return Math.round(n * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, CharSequence text, float size, int colour) {
        TextView v = new TextView(c);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(colour);
        return v;
    }

    /** A line of text to tap, at least as high as a finger needs. */
    static TextView button(Context c, CharSequence text, int colour, Runnable action) {
        TextView v = text(c, text, 16, colour);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setMinHeight(dp(c, 48));
        v.setBackground(Theme.press(v.getContext()));
        v.setOnClickListener(x -> action.run());
        return v;
    }

    static LinearLayout column(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    /** The top of a page: its name, and one thing to do. */
    static LinearLayout head(Context c, View title, View action) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(action);
        return row;
    }

    static TextView title(Context c, int text) { return title(c, c.getString(text)); }

    static TextView title(Context c, String text) {
        TextView v = text(c, text, 26, Theme.ink);
        v.setMinHeight(dp(c, 48));
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    static void say(Context c, int text) {
        Toast.makeText(c, text, Toast.LENGTH_LONG).show();
    }

    /** Opens the first of these that works on this phone. */
    static boolean open(Context c, Intent... ways) {
        for (Intent intent : ways) {
            try {
                c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (RuntimeException e) {
                // No app for it, or not allowed.
            }
        }
        say(c, R.string.cannot_open);
        return false;
    }

    static void hideKeyboard(View v) {
        v.getContext().getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    /** A search field for in a dialog. */
    static EditText search(Context c, int hint, java.util.function.Consumer<String> typed) {
        EditText v = new EditText(c);
        v.setHint(hint);
        v.setHintTextColor(Theme.soft);
        v.setTextColor(Theme.ink);
        v.setTextCursorDrawable(Theme.cursor(c));
        v.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Theme.soft));
        v.setSingleLine();
        v.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        v.setMinimumHeight(dp(c, 52));
        v.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void afterTextChanged(android.text.Editable s) { typed.accept(s.toString().trim()); }
        });
        return v;
    }

    /** Shows a dialog with a search field and its list. The list keeps its height, so nothing jumps while typing. */
    static AlertDialog searchable(AlertDialog.Builder builder, EditText search, android.widget.ListView list) {
        Context c = builder.getContext();
        LinearLayout box = column(c);
        LinearLayout.LayoutParams top = new LinearLayout.LayoutParams(-1, -2);
        top.setMargins(dp(c, 20), dp(c, 8), dp(c, 20), 0);
        box.addView(search, top);
        int full = dp(c, 420);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, full, 1);
        box.addView(list, size);
        AlertDialog dialog = builder.setView(box).show();
        android.view.Window window = dialog.getWindow();
        // Android doesn't make a dialog smaller for the keyboard. So it stays near the top, and the
        // list gives up what the keyboard covers; that way the button stays in view.
        window.setGravity(Gravity.TOP);
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        View all = window.getDecorView();
        all.setOnApplyWindowInsetsListener((v, insets) -> {
            int keyboard = android.view.WindowInsets.Type.ime(), covered = insets.getInsets(keyboard).bottom;
            int height = insets.isVisible(keyboard) ? Math.max(dp(c, 104), size.height - covered) : full;
            if (height != size.height) {
                size.height = height;
                list.post(() -> list.setLayoutParams(size));
            }
            return v.onApplyWindowInsets(insets);
        });
        all.requestApplyInsets();
        return dialog;
    }

    /** A list of choices. */
    static final class Menu {
        private final Context context;
        private final List<String> names = new ArrayList<>();
        private final List<Runnable> actions = new ArrayList<>();

        private Runnable cancelled = () -> {};

        Menu(Context context) { this.context = context; }

        /** For when nothing is chosen. */
        Menu onCancel(Runnable action) {
            cancelled = action;
            return this;
        }

        Menu add(int name, Runnable action) { return add(context.getString(name), action); }

        Menu add(String name, Runnable action) {
            names.add(name);
            actions.add(action);
            return this;
        }

        void show(CharSequence title) {
            Theme.dialog(context).setTitle(title).setOnCancelListener(d -> cancelled.run())
                    .setItems(names.toArray(new String[0]), (d, i) -> actions.get(i).run()).show();
        }
    }

    static void ask(Context c, int title, String help, String value, boolean secret, Consumer<String> answer) {
        AlertDialog.Builder builder = Theme.dialog(c);
        EditText field = new EditText(builder.getContext());
        field.setTextColor(Theme.ink);
        field.setTextCursorDrawable(Theme.cursor(c));
        field.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Theme.soft));
        field.setText(value);
        field.setSelection(value.length());
        field.setSingleLine();
        field.setInputType(secret ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        FrameLayout box = new FrameLayout(c);
        int side = dp(c, 20);
        box.setPadding(side, dp(c, 8), side, 0);
        box.addView(field);
        AlertDialog dialog = builder.setTitle(title).setMessage(help).setView(box)
                .setPositiveButton(R.string.save, (d, w) -> answer.accept(field.getText().toString().trim()))
                .setNegativeButton(R.string.cancel, null).create();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        Theme.dress(dialog);
        field.requestFocus();
    }

    private Ui() {}
}
