package nl.wouterbrozius.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/** Two colours, the background and the text. Everything else on the screen is a mix of them. */
final class Theme {
    static int paper = Color.BLACK, ink = Color.WHITE, soft, raised;

    private record Preset(int name, int paper, int ink) {}
    private static final Preset[] PRESETS = {
        new Preset(R.string.theme_black, 0xff000000, 0xffffffff),
        new Preset(R.string.theme_white, 0xffffffff, 0xff000000),
        new Preset(R.string.theme_paper, 0xfff4ecdc, 0xff3b2f24),
        new Preset(R.string.theme_night, 0xff0b1526, 0xffd6e2f5),
        new Preset(R.string.theme_forest, 0xff0f1d15, 0xffd8ead9),
        new Preset(R.string.theme_wine, 0xff230d14, 0xfff5dde2),
        new Preset(R.string.theme_amber, 0xff000000, 0xffffb547),
    };
    /** Less difference than this and you can't find your way back to the settings. */
    private static final double READABLE = 2.5;

    private static SharedPreferences store(Context c) { return c.getSharedPreferences("theme", Context.MODE_PRIVATE); }

    /** Before anything is drawn. */
    static void apply(Activity activity) {
        paper = store(activity).getInt("paper", Color.BLACK);
        ink = store(activity).getInt("ink", Color.WHITE);
        soft = mix(0.6f);
        raised = mix(0.11f);
        Window window = activity.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(paper));
        int dark = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        window.getDecorView().getWindowInsetsController().setSystemBarsAppearance(light() ? dark : 0, dark);
    }

    private static int mix(float much) {
        return Color.rgb(Math.round(Color.red(paper) + much * (Color.red(ink) - Color.red(paper))),
                Math.round(Color.green(paper) + much * (Color.green(ink) - Color.green(paper))),
                Math.round(Color.blue(paper) + much * (Color.blue(ink) - Color.blue(paper))));
    }

    private static double contrast(int a, int b) {
        double x = Color.luminance(a) + 0.05, y = Color.luminance(b) + 0.05;
        return Math.max(x, y) / Math.min(x, y);
    }

    /** Whether Android's own parts (status bar, dialogs) need dark text. */
    static boolean light() { return contrast(paper, Color.BLACK) > contrast(paper, Color.WHITE); }

    static AlertDialog.Builder dialog(Context c) {
        return new AlertDialog.Builder(c, light() ? R.style.DialogLight : R.style.Dialog) {
            @Override
            public AlertDialog show() {
                AlertDialog dialog = super.show();
                dress(dialog);
                return dialog;
            }
        };
    }

    /**
     * Colours everything in a dialog that is on screen. Phone makers fill in colours of their own
     * (dark text on a dark dialog, on a Motorola in light mode), so nothing is left to the phone.
     */
    static void dress(AlertDialog dialog) {
        Context c = dialog.getContext();
        dialog.getWindow().setBackgroundDrawable(new InsetDrawable(round(c, raised, 28), Ui.dp(c, 16)));
        for (int id : new int[] { c.getResources().getIdentifier("alertTitle", "id", "android"), android.R.id.message }) {
            TextView text = id == 0 ? null : dialog.findViewById(id);
            if (text != null) text.setTextColor(ink);
        }
        for (int which : new int[] { AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE }) {
            Button button = dialog.getButton(which);
            if (button != null) button.setTextColor(new ColorStateList(new int[][] { { -android.R.attr.state_enabled }, {} }, new int[] { mix(0.35f), ink }));
        }
        ListView list = dialog.getListView();
        if (list == null) return;
        // The rows come later, and more of them while scrolling.
        list.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, View row) {
                if (!(row instanceof TextView text)) return;
                text.setTextColor(ink);
                text.setCompoundDrawableTintList(ColorStateList.valueOf(ink));
                if (text instanceof CheckedTextView box) box.setCheckMarkTintList(ColorStateList.valueOf(ink));
            }
            @Override public void onChildViewRemoved(View parent, View row) {}
        });
    }

    private static GradientDrawable round(Context c, int colour, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(colour);
        shape.setCornerRadius(Ui.dp(c, radius));
        return shape;
    }

    static Drawable press(Context c) {
        return new RippleDrawable(ColorStateList.valueOf(ink & 0xffffff | 0x40000000), null, round(c, Color.WHITE, 8));
    }

    static Drawable bubble(Context c) { return round(c, raised, 12); }

    static Drawable bar(Context c, int colour) { return round(c, colour, 2); }

    /** A box in the colour of a calendar: filled if it is on. */
    static Drawable check(Context c, int colour, boolean on) {
        GradientDrawable shape = round(c, on ? colour : Color.TRANSPARENT, 4);
        shape.setStroke(Ui.dp(c, 2), colour);
        return shape;
    }

    static Drawable box(Context c) { return round(c, raised, 20); }

    static Drawable cursor(Context c) {
        GradientDrawable shape = round(c, ink, 0);
        shape.setSize(Ui.dp(c, 2), 0);
        return shape;
    }

    // ---------- Choosing ----------
    static void choose(HomeActivity home) {
        AlertDialog.Builder builder = dialog(home).setTitle(R.string.colours).setNegativeButton(R.string.cancel, null);
        Context c = builder.getContext();
        LinearLayout list = Ui.column(c);
        int side = Ui.dp(c, 20), gap = Ui.dp(c, 8);
        list.setPadding(side, gap, side, 0);
        AlertDialog[] dialog = new AlertDialog[1];
        for (Preset p : PRESETS) {
            TextView row = sample(c, c.getString(p.name), p.paper, p.ink);
            row.setOnClickListener(v -> { dialog[0].dismiss(); save(home, p.paper, p.ink); });
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2);
            place.bottomMargin = gap;
            list.addView(row, place);
        }
        list.addView(Ui.button(c, c.getString(R.string.own_paper), ink, () -> { dialog[0].dismiss(); pick(home, true); }));
        list.addView(Ui.button(c, c.getString(R.string.own_ink), ink, () -> { dialog[0].dismiss(); pick(home, false); }));
        ScrollView scroll = new ScrollView(c);
        scroll.addView(list);
        dialog[0] = builder.setView(scroll).show();
    }

    private static TextView sample(Context c, String text, int paper, int ink) {
        TextView v = Ui.text(c, text, 17, ink);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setMinHeight(Ui.dp(c, 48));
        v.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0);
        colour(v, paper, ink);
        return v;
    }

    private static void colour(TextView v, int paper, int ink) {
        GradientDrawable back = round(v.getContext(), paper, 12);
        back.setStroke(Ui.dp(v.getContext(), 1), 0xff808080);
        v.setBackground(back);
        v.setTextColor(ink);
    }

    /** One of the two colours, with sliders for hue, saturation and brightness. */
    private static void pick(HomeActivity home, boolean background) {
        AlertDialog.Builder builder = dialog(home).setTitle(background ? R.string.own_paper : R.string.own_ink);
        Context c = builder.getContext();
        float[] hsv = new float[3];
        Color.colorToHSV(background ? paper : ink, hsv);
        LinearLayout box = Ui.column(c);
        int side = Ui.dp(c, 20);
        box.setPadding(side, Ui.dp(c, 8), side, 0);
        TextView sample = sample(c, "", paper, ink);
        box.addView(sample);
        SeekBar[] sliders = new SeekBar[3];
        AlertDialog[] dialog = new AlertDialog[1];
        Runnable show = () -> {
            int chosen = Color.HSVToColor(hsv), back = background ? chosen : paper, text = background ? ink : chosen;
            boolean readable = contrast(back, text) >= READABLE;
            colour(sample, back, text);
            sample.setText(readable ? R.string.sample : R.string.unreadable);
            // A warning in unreadable colours would be no use.
            if (!readable) sample.setTextColor(contrast(back, Color.BLACK) > contrast(back, Color.WHITE) ? Color.BLACK : Color.WHITE);
            if (dialog[0] != null) dialog[0].getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(readable);
        };
        int[] names = { R.string.hue, R.string.saturation, R.string.brightness };
        for (int i = 0; i < 3; i++) {
            int part = i, most = i == 0 ? 359 : 100;
            TextView name = Ui.text(c, c.getString(names[i]), 14, soft);
            name.setPadding(0, Ui.dp(c, 14), 0, Ui.dp(c, 4));
            box.addView(name);
            SeekBar slider = sliders[i] = new SeekBar(c);
            slider.setMax(most);
            slider.setThumbTintList(ColorStateList.valueOf(ink));
            slider.setProgressTintList(ColorStateList.valueOf(ink));
            slider.setProgressBackgroundTintList(ColorStateList.valueOf(soft));
            slider.setProgress(Math.round(i == 0 ? hsv[0] : hsv[i] * 100));
            slider.setContentDescription(c.getString(names[i]));
            slider.setMinimumHeight(Ui.dp(c, 40));
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                    hsv[part] = part == 0 ? value : value / 100f;
                    show.run();
                }
                @Override public void onStartTrackingTouch(SeekBar bar) {}
                @Override public void onStopTrackingTouch(SeekBar bar) {}
            });
            box.addView(slider);
        }
        ScrollView scroll = new ScrollView(c);
        scroll.addView(box);
        dialog[0] = builder.setView(scroll).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    int chosen = Color.HSVToColor(hsv);
                    save(home, background ? chosen : paper, background ? ink : chosen);
                }).show();
        show.run();
    }

    private static void save(HomeActivity home, int paper, int ink) {
        store(home).edit().putInt("paper", paper).putInt("ink", ink).apply();
        home.rebuild();
    }

    private Theme() {}
}
