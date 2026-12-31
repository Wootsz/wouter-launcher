package nl.wouterbrozius.launcher;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Paint;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Your to-do lists, with the latest notes below them. */
final class TodoPage extends LinearLayout {
    private static final String NOTES_APP = "nl.wouterbrozius.notes";

    private final HomeActivity home;
    private final Notes notes;
    private final LinearLayout list, adding;
    private final EditText field;
    private final View newList;
    private String target; // id of the list that new items go to
    private String drawn; // what is on screen, to leave it alone if nothing changed

    TodoPage(HomeActivity home, Notes notes) {
        super(home);
        this.home = home;
        this.notes = notes;
        setOrientation(VERTICAL);
        int side = Ui.dp(home, 24);
        setPadding(side, Ui.dp(home, 24), side, Ui.dp(home, 28));
        newList = Ui.button(home, home.getString(R.string.new_list), Theme.soft,
                () -> Ui.ask(home, R.string.list_name, null, "", false, name -> { if (!name.isEmpty()) notes.newList(name); }));
        addView(Ui.head(home, Ui.title(home, R.string.todo), newList));
        list = Ui.column(home);
        ScrollView scroll = new ScrollView(home);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        addView(scroll, new LayoutParams(-1, 0, 1));

        field = new EditText(home);
        field.setTextColor(Theme.ink);
        field.setHintTextColor(Theme.soft);
        field.setTextSize(17);
        field.setBackground(null);
        field.setTextCursorDrawable(Theme.cursor(field.getContext()));
        field.setPadding(0, 0, 0, 0);
        field.setMinHeight(Ui.dp(home, 48));
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setOnEditorActionListener((v, action, event) -> { add(); return true; }); // the keyboard stays, for the next one
        TextView add = Ui.button(home, home.getString(R.string.add), Theme.ink, this::add);
        add.setPadding(side, 0, 0, 0);
        adding = Ui.head(home, field, add);
        addView(adding);
        refresh();
    }

    private Notes.Todo target() {
        List<Notes.Todo> todos = notes.todos();
        for (Notes.Todo t : todos) if (t.id.equals(target)) return t;
        return todos.isEmpty() ? null : todos.get(0);
    }

    private void add() {
        String text = field.getText().toString().trim();
        Notes.Todo todo = target();
        if (text.isEmpty() || todo == null) return;
        field.setText("");
        notes.change(todo, TodoText.ADD, text);
    }

    private String nameOf(String title) { return title.isEmpty() ? home.getString(R.string.untitled) : title; }

    void refresh() {
        boolean connected = notes.connected();
        List<Notes.Todo> todos = notes.todos();
        List<String> bodies = new ArrayList<>();
        for (Notes.Todo t : todos) bodies.add(t.id + t.body());
        Notes.Todo target = target();
        String now = connected + "|" + notes.status() + "|" + (target == null ? "" : target.id) + "|" + bodies + "|" + notes.notes();
        if (now.equals(drawn)) return;
        drawn = now;

        list.removeAllViews();
        newList.setVisibility(connected ? VISIBLE : INVISIBLE);
        adding.setVisibility(connected && target != null ? VISIBLE : GONE);
        if (!connected) {
            TextView help = Ui.text(home, home.getString(R.string.connect_notes), 16, Theme.soft);
            help.setPadding(0, Ui.dp(home, 8), 0, Ui.dp(home, 8));
            list.addView(help);
            list.addView(Ui.button(home, home.getString(R.string.open_notes), Theme.ink, () -> openNotes(null)));
            return;
        }
        if (notes.status() != Notes.Status.OK) {
            list.addView(Ui.text(home, home.getString(notes.status() == Notes.Status.OFFLINE ? R.string.offline : R.string.sync_failed), 14, Theme.soft));
        }
        if (target == null) list.addView(Ui.text(home, home.getString(R.string.no_lists), 16, Theme.soft));
        else field.setHint(home.getString(R.string.add_to, nameOf(TodoText.title(target.body()))));
        for (Notes.Todo todo : todos) {
            String body = todo.body(), title = nameOf(TodoText.title(body));
            // Tapping a list chooses it for adding; the chosen one is white.
            TextView head = Ui.button(home, title, todo == target ? Theme.ink : Theme.soft, () -> { this.target = todo.id; refresh(); });
            head.setTextSize(19);
            head.setPadding(0, Ui.dp(home, 10), 0, 0);
            head.setOnLongClickListener(v -> {
                new Ui.Menu(home).add(R.string.remove_ticked, () -> notes.change(todo, TodoText.CLEAR, ""))
                        .add(R.string.open_in_notes, () -> openNotes("#todos")).show(title);
                return true;
            });
            list.addView(head);
            for (TodoText.Item item : TodoText.items(body)) list.addView(row(todo, item));
        }
        LinearLayout notesHead = Ui.head(home, Ui.button(home, home.getString(R.string.notes), Theme.ink, () -> openNotes(null)),
                Ui.button(home, home.getString(R.string.new_note), Theme.soft, () -> openNotes("#new")));
        ((TextView) notesHead.getChildAt(0)).setTextSize(19);
        notesHead.setPadding(0, Ui.dp(home, 18), 0, 0);
        list.addView(notesHead);
        for (Notes.Note note : notes.notes()) {
            TextView line = Ui.button(home, nameOf(note.title()), Theme.ink, () -> openNotes("#n/" + note.id()));
            line.setSingleLine();
            line.setEllipsize(android.text.TextUtils.TruncateAt.END);
            list.addView(line);
        }
    }

    private View row(Notes.Todo todo, TodoText.Item item) {
        LinearLayout row = new LinearLayout(home);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(home, 44));
        row.setBackground(Theme.press(row.getContext()));
        TextView box = Ui.text(home, item.done() ? "☑" : "☐", 20, item.done() ? Theme.soft : Theme.ink);
        row.addView(box, new LayoutParams(Ui.dp(home, 36), -2));
        TextView text = Ui.text(home, item.text(), 17, item.done() ? Theme.soft : Theme.ink);
        if (item.done()) text.setPaintFlags(text.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        row.addView(text, new LayoutParams(0, -2, 1));
        row.setOnClickListener(v -> notes.change(todo, item.done() ? TodoText.UNTICK : TodoText.TICK, item.text()));
        row.setOnLongClickListener(v -> {
            new Ui.Menu(home).add(R.string.remove, () -> notes.change(todo, TodoText.REMOVE, item.text())).show(item.text());
            return true;
        });
        return row;
    }

    /** In the Notes app if it's installed, otherwise in the browser. */
    private void openNotes(String place) {
        try {
            home.getPackageManager().getPackageInfo(NOTES_APP, 0);
            Intent intent = new Intent("nl.wouterbrozius.notes.OPEN").setComponent(new ComponentName(NOTES_APP, NOTES_APP + ".OpenActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
            if (place != null) intent.putExtra("hash", place);
            Ui.open(home, intent);
        } catch (PackageManager.NameNotFoundException e) {
            Ui.open(home, new Intent(Intent.ACTION_VIEW, Uri.parse(Config.NOTES + (place == null ? "" : place))));
        }
    }
}
