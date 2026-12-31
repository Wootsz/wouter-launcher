package nl.wouterbrozius.launcher;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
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
    private boolean pulling, closing;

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

        search = new EditText(context) {
            /** One press of Back closes the drawer, also while the keyboard is up. */
            @Override
            public boolean onKeyPreIme(int key, KeyEvent e) {
                if (key != KeyEvent.KEYCODE_BACK || !open) return super.onKeyPreIme(key, e);
                if (e.getAction() == KeyEvent.ACTION_UP) close(true);
                return true;
            }
        };
        search.setHint(R.string.search);
        search.setHintTextColor(Theme.soft);
        search.setTextColor(Theme.ink);
        search.setTextSize(20);
        search.setBackground(Theme.box(context));
        search.setTextCursorDrawable(Theme.cursor(search.getContext()));
        search.setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 20), 0);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setSingleLine();
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        LayoutParams place = new LayoutParams(-1, Ui.dp(context, 68));
        place.bottomMargin = Ui.dp(context, 12);
        addView(search, place);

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
        // Looking through the list instead of typing: make room for it.
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) { if (state == SCROLL_STATE_TOUCH_SCROLL) Ui.hideKeyboard(v); }
            @Override public void onScroll(AbsListView v, int first, int visible, int all) {}
        });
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
        search.requestFocus();
        post(() -> { if (open) getContext().getSystemService(InputMethodManager.class).showSoftInput(search, 0); });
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

    /**
     * Pulling down while the list is at the top closes the drawer. This looks at every touch before
     * the list does: once the list has started scrolling, it keeps the rest of the touch to itself.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                downX = e.getX();
                downY = e.getY();
                pulling = open && atTop();
                closing = false;
            }
            case MotionEvent.ACTION_POINTER_DOWN -> pulling = false;
            case MotionEvent.ACTION_MOVE -> {
                float dy = e.getY() - downY;
                if (pulling && dy > slop * 2 && dy > Math.abs(e.getX() - downX) && atTop()) {
                    pulling = false;
                    closing = true;
                    // The row under the finger must not think it was tapped or held.
                    MotionEvent cancel = MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    close(true);
                }
            }
            default -> { }
        }
        return closing || super.dispatchTouchEvent(e);
    }

    private boolean atTop() { return !list.canScrollVertically(-1); }
}
