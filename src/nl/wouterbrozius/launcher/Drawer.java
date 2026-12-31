package nl.wouterbrozius.launcher;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import java.util.List;

/** All apps, as a list with a search box. Slides over the pages. */
final class Drawer extends LinearLayout {
    private final Apps apps;
    private final EditText search;
    private final ListView list;
    private final int slop;
    private List<Apps.App> shown = List.of();
    private boolean open;
    private float downX, downY;

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View old, ViewGroup parent) {
            View row = old != null ? old : Apps.row(getContext());
            apps.fill(row, shown.get(i));
            return row;
        }
    };

    Drawer(Context context, Apps apps) {
        super(context);
        this.apps = apps;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.paper);
        setClickable(true); // so touches don't reach the page behind it
        setVisibility(GONE);
        int side = Ui.dp(context, 24);
        setPadding(side, Ui.dp(context, 8), side, 0);

        search = new EditText(context);
        search.setHint(R.string.search);
        search.setHintTextColor(Theme.soft);
        search.setTextColor(Theme.ink);
        search.setTextSize(20);
        search.setBackground(null);
        search.setTextCursorDrawable(Theme.cursor(search.getContext()));
        search.setPadding(0, 0, 0, 0);
        search.setMinHeight(Ui.dp(context, 56));
        search.setSingleLine();
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        addView(search, new LayoutParams(-1, -2));

        list = new ListView(context);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent); // the rows show the touch themselves
        list.setDrawSelectorOnTop(false);
        list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, Ui.dp(context, 24));
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, row, i, id) -> apps.open(row, shown.get(i)));
        list.setOnItemLongClickListener((p, row, i, id) -> { apps.menu(context, shown.get(i)); return true; });
        addView(list, new LayoutParams(-1, 0, 1));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { refresh(); list.setSelection(0); }
        });
        // Enter opens the first app found.
        search.setOnEditorActionListener((v, action, event) -> {
            if (!shown.isEmpty() && search.length() > 0) apps.open(search, shown.get(0));
            return true;
        });
    }

    void refresh() {
        shown = apps.find(search.getText().toString());
        adapter.notifyDataSetChanged();
    }

    boolean isOpen() { return open; }

    void open() {
        if (open) return;
        open = true;
        refresh();
        setVisibility(VISIBLE);
        setAlpha(0);
        setTranslationY(Ui.dp(getContext(), 80));
        animate().alpha(1).translationY(0).setDuration(180).setInterpolator(new DecelerateInterpolator(1.7f)).withLayer().withEndAction(null);
    }

    void close(boolean smoothly) {
        if (!open) return;
        open = false;
        Ui.hideKeyboard(this);
        Runnable end = () -> {
            setVisibility(GONE);
            search.setText("");
            search.clearFocus();
            list.setSelection(0);
        };
        animate().cancel();
        if (smoothly) animate().alpha(0).translationY(Ui.dp(getContext(), 80)).setDuration(130).withLayer().withEndAction(end);
        else end.run();
    }

    /** Pulling the list down when it is already at the top closes the drawer. */
    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = list.canScrollVertically(-1) ? Float.MAX_VALUE : e.getY();
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && downY != Float.MAX_VALUE) {
            float dy = e.getY() - downY;
            if (dy < -slop) downY = Float.MAX_VALUE; // scrolling the list
            else if (dy > slop * 4 && dy > 2 * Math.abs(e.getX() - downX)) {
                close(true);
                return true;
            }
        }
        return false;
    }
}
