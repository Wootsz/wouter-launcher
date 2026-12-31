package nl.wouterbrozius.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.icu.text.TimeZoneNames;
import android.icu.util.TimeZone;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.app.AlertDialog;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextClock;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;

/** The time in other places, below the big clock. */
final class Clocks extends LinearLayout {
    private record Place(String zone, String name, String folded) {}

    private final HomeActivity home;
    private final SharedPreferences store;

    Clocks(HomeActivity home) {
        super(home);
        this.home = home;
        store = home.getSharedPreferences("clocks", Context.MODE_PRIVATE);
        setOrientation(VERTICAL);
        draw();
    }

    private List<String> zones() {
        List<String> zones = new ArrayList<>();
        try {
            JSONArray saved = new JSONArray(store.getString("zones", "[]"));
            for (int i = 0; i < saved.length(); i++) zones.add(saved.getString(i));
        } catch (JSONException e) {
            // Never written by us; start over.
        }
        return zones;
    }

    private void save(List<String> zones) {
        store.edit().putString("zones", new JSONArray(zones).toString()).apply();
        draw();
    }

    private static String city(String zone) {
        String name = TimeZoneNames.getInstance(Locale.getDefault()).getExemplarLocationName(zone);
        return name != null ? name : zone.substring(zone.lastIndexOf('/') + 1).replace('_', ' ');
    }

    private void draw() {
        removeAllViews();
        for (String zone : zones()) {
            LinearLayout row = new LinearLayout(home);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.dp(home, 40));
            row.setBackground(Theme.press(home));
            row.addView(clock(zone, "HH:mm", "h:mm a", Theme.ink), new LayoutParams(Ui.dp(home, 84), -2));
            TextView name = Ui.text(home, city(zone), 16, Theme.soft);
            name.setSingleLine();
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(name, new LayoutParams(0, -2, 1));
            row.addView(clock(zone, "EEE", "EEE", Theme.soft)); // it may be another day there
            row.setOnClickListener(v -> new Ui.Menu(home).add(R.string.add_clock, this::add)
                    .add(R.string.remove_clock, () -> { List<String> left = zones(); left.remove(zone); save(left); }).show(city(zone)));
            addView(row);
        }
    }

    private TextClock clock(String zone, String hours24, String hours12, int colour) {
        TextClock v = new TextClock(home);
        v.setTimeZone(zone);
        v.setFormat24Hour(hours24);
        v.setFormat12Hour(hours12);
        v.setTextSize(16);
        v.setTextColor(colour);
        return v;
    }

    // ---------- Adding ----------
    void add() {
        Ui.disk.execute(() -> {
            List<Place> places = new ArrayList<>();
            for (String zone : TimeZone.getAvailableIDs(TimeZone.SystemTimeZoneType.CANONICAL_LOCATION, null, null)) {
                String country = new Locale("", TimeZone.getRegion(zone)).getDisplayCountry(), city = city(zone);
                String name = country.isEmpty() || country.equals(city) ? city : city + ", " + country;
                places.add(new Place(zone, name, Apps.fold(name)));
            }
            Collator order = Collator.getInstance();
            places.sort((a, b) -> order.compare(a.name, b.name));
            Ui.main.post(() -> { if (!home.isDestroyed()) choose(places); });
        });
    }

    private void choose(List<Place> places) {
        AlertDialog.Builder builder = Theme.dialog(home).setTitle(R.string.add_clock).setNegativeButton(R.string.cancel, null);
        Context c = builder.getContext();
        int side = Ui.dp(c, 24);
        List<Place> shown = new ArrayList<>(places);
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View old, ViewGroup parent) {
                TextView row = (TextView) old;
                if (row == null) {
                    row = Ui.text(c, "", 17, Theme.ink);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setMinHeight(Ui.dp(c, 52));
                    row.setPadding(side, 0, side, 0);
                }
                row.setText(shown.get(i).name);
                return row;
            }
        };
        EditText search = new EditText(c);
        search.setHint(R.string.search_place);
        search.setHintTextColor(Theme.soft);
        search.setTextColor(Theme.ink);
        search.setTextCursorDrawable(Theme.cursor(c));
        search.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Theme.soft));
        search.setSingleLine();
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setMinHeight(Ui.dp(c, 52));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void afterTextChanged(Editable s) {
                String wanted = Apps.fold(s.toString().trim());
                shown.clear();
                for (Place p : places) if (p.folded.contains(wanted)) shown.add(p);
                adapter.notifyDataSetChanged();
            }
        });
        ListView list = new ListView(c);
        list.setDivider(null);
        list.setAdapter(adapter);
        LinearLayout box = Ui.column(c);
        LayoutParams top = new LayoutParams(-1, -2);
        top.setMargins(Ui.dp(c, 20), Ui.dp(c, 8), Ui.dp(c, 20), 0);
        box.addView(search, top);
        box.addView(list, new LayoutParams(-1, Ui.dp(c, 300)));
        AlertDialog dialog = builder.setView(box).show();
        list.setOnItemClickListener((p, row, i, id) -> {
            List<String> zones = zones();
            if (!zones.contains(shown.get(i).zone)) zones.add(shown.get(i).zone);
            save(zones);
            Ui.hideKeyboard(search);
            dialog.dismiss();
        });
    }
}
