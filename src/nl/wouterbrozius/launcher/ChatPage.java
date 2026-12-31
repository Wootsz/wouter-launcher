package nl.wouterbrozius.launcher;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.InputType;
import android.text.format.DateFormat;
import android.text.util.Linkify;
import android.util.AtomicFile;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Date;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * A chat with Claude: claude.ai itself, or with an API key a chat of our own. Questions can also go
 * to the Claude app. Our own conversation stays until you start a new one.
 */
final class ChatPage extends LinearLayout {
    private static final String CLAUDE_APP = "com.anthropic.claude";

    private final HomeActivity home;
    private final SharedPreferences store;
    private final AtomicFile file;
    private final LinearLayout list, input;
    private final ScrollView scroll;
    private final EditText field;
    private final TextView send;
    private final ClaudeSite site;
    private final Widgets widgets;
    private boolean inView;

    // Only ever added to: Claude's thinking in it is tied to everything before it.
    private JSONArray messages = new JSONArray();
    private String system;
    private Claude running;
    private TextView answer; // the one being written

    ChatPage(HomeActivity home, Widgets widgets) {
        super(home);
        this.home = home;
        this.widgets = widgets;
        store = home.getSharedPreferences("chat", HomeActivity.MODE_PRIVATE);
        file = new AtomicFile(new File(home.getFilesDir(), "chat.json"));
        setOrientation(VERTICAL);
        int side = Ui.dp(home, 24);
        setPadding(0, Ui.dp(home, 12), 0, Ui.dp(home, 24));
        View name = Ui.title(home, R.string.claude);
        name.setOnClickListener(v -> settings());
        LinearLayout head = Ui.head(home, name, Ui.button(home, home.getString(R.string.new_chat), Theme.soft, this::startOver));
        TextView menu = Ui.button(home, home.getString(R.string.menu), Theme.soft, this::settings);
        menu.setPadding(side, 0, 0, 0);
        head.addView(menu);
        head.setPadding(side, 0, side, 0);
        addView(head);
        LinearLayout added = widgets.column(Pages.CLAUDE);
        added.setPadding(side, 0, side, 0);
        addView(added);
        site = new ClaudeSite(home);
        addView(site, new LayoutParams(-1, 0, 1));

        list = Ui.column(home);
        list.setPadding(side, 0, side, 0);
        scroll = new ScrollView(home);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        addView(scroll, new LayoutParams(-1, 0, 1));
        // When the keyboard comes up, the end of the conversation stays in view.
        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (b - t < ob - ot) toEnd(); });

        field = new EditText(home);
        field.setHint(R.string.ask);
        field.setHintTextColor(Theme.soft);
        field.setTextColor(Theme.ink);
        field.setTextSize(17);
        field.setBackground(null);
        field.setTextCursorDrawable(Theme.cursor(field.getContext()));
        field.setPadding(0, Ui.dp(home, 12), 0, Ui.dp(home, 12));
        field.setMaxLines(6);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        send = Ui.button(home, home.getString(R.string.send), Theme.ink, this::sendOrStop);
        send.setPadding(side, 0, 0, 0);
        input = Ui.head(home, field, send);
        input.setGravity(Gravity.BOTTOM);
        input.setPadding(side, 0, side, 0);
        addView(input);
        load();
        draw();
    }

    boolean busy() { return running != null; }

    // ---------- claude.ai ----------
    private boolean usesSite() { return !Secret.has(home, Secret.CLAUDE) && !store.getBoolean("app", false); }

    /** Whether this page is the one on screen. */
    void setInView(boolean on) {
        inView = on;
        if (on && usesSite()) site.show();
        else site.pause();
    }

    boolean back() { return usesSite() && site.back(); }
    void close() { site.close(); }

    // ---------- Asking ----------
    private void sendOrStop() {
        if (running != null) {
            running.stop();
            return;
        }
        String question = field.getText().toString().trim(), key = Secret.get(home, Secret.CLAUDE);
        if (question.isEmpty()) return;
        if (key == null) {
            askClaudeApp(question);
            return;
        }
        if (messages.length() == 0) {
            system = "You are chatting on a page of the home screen of the user's Android phone. The screen is small, so answer briefly unless asked for more, "
                    + "in the language of the user. Only simple Markdown is shown: headings, lists, bold, italic and code; no tables. "
                    + "You can't see or do anything on the phone. This conversation started on "
                    + DateFormat.format("EEEE d MMMM yyyy, HH:mm", new Date()) + ".";
        }
        int before = messages.length();
        try {
            messages.put(new JSONObject().put("role", "user").put("content", question));
        } catch (JSONException e) {
            return;
        }
        if (before == 0) list.removeAllViews();
        else if (list.getChildAt(list.getChildCount() - 1).getTag() == NOTICE) list.removeViewAt(list.getChildCount() - 1);
        TextView mine = addMessage("user", question);
        answer = addMessage("assistant", "");
        answer.setText(R.string.thinking);
        answer.setTextColor(Theme.soft);
        field.setText("");
        send.setText(R.string.stop);
        toEnd();

        running = new Claude(new Claude.Listener() {
            @Override
            public void onText(String soFar) {
                if (answer != null) show(soFar);
            }

            @Override
            public void onEnd(Claude.End end, JSONArray content, String problem) {
                running = null;
                send.setText(R.string.send);
                if (content != null) {
                    try {
                        messages.put(new JSONObject().put("role", "assistant").put("content", content));
                    } catch (JSONException e) {
                        return;
                    }
                    show(textOf(content));
                    if (end == Claude.End.CUT_OFF) notice(home.getString(R.string.cut_off));
                    save();
                } else {
                    // Nothing to keep: put everything back as it was, with the question ready to send again.
                    messages.remove(before);
                    list.removeView(mine);
                    list.removeView(answer);
                    if (field.length() == 0) {
                        field.setText(question);
                        field.setSelection(question.length());
                    }
                    if (end != Claude.End.STOPPED) {
                        notice(switch (end) {
                            case REFUSED -> home.getString(R.string.refused);
                            case BAD_KEY -> home.getString(R.string.bad_key);
                            case OFFLINE -> home.getString(R.string.chat_offline);
                            default -> home.getString(R.string.chat_failed, String.valueOf(problem));
                        });
                    }
                }
                answer = null;
            }
        });
        running.ask(key, model(), system, messages);
    }

    private void show(String text) {
        boolean atEnd = !scroll.canScrollVertically(1);
        answer.setTextColor(Theme.ink);
        answer.setText(Markdown.show(text));
        if (atEnd) toEnd(); // not if you scrolled back to read
    }

    private void toEnd() { scroll.post(() -> scroll.scrollTo(0, list.getHeight())); }

    // ---------- Drawing ----------
    private static final Object NOTICE = new Object();

    private void notice(String text) {
        TextView v = Ui.text(home, text, 15, Theme.soft);
        v.setTag(NOTICE);
        v.setPadding(0, Ui.dp(home, 8), 0, Ui.dp(home, 8));
        list.addView(v);
        toEnd();
    }

    private TextView addMessage(String role, String text) {
        TextView v = Ui.text(home, "", 16, Theme.ink);
        v.setLineSpacing(0, 1.15f);
        v.setTextIsSelectable(true);
        LayoutParams place = new LayoutParams(-1, -2);
        place.topMargin = Ui.dp(home, 12);
        if (role.equals("user")) {
            v.setText(text);
            v.setBackground(Theme.bubble(home));
            int inside = Ui.dp(home, 12);
            v.setPadding(inside, inside, inside, inside);
        } else {
            v.setAutoLinkMask(Linkify.WEB_URLS);
            v.setLinkTextColor(Theme.ink);
            v.setText(Markdown.show(text));
        }
        list.addView(v, place);
        return v;
    }

    private static String textOf(JSONArray content) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < content.length(); i++) {
            JSONObject block = content.optJSONObject(i);
            if (block.optString("type").equals("text")) text.append(block.optString("text"));
        }
        return text.toString();
    }

    private void draw() {
        list.removeAllViews();
        boolean ready = Secret.has(home, Secret.CLAUDE), web = usesSite();
        site.setVisibility(web ? VISIBLE : GONE);
        scroll.setVisibility(web ? GONE : VISIBLE);
        input.setVisibility(web ? GONE : VISIBLE);
        if (!web) site.close();
        else if (inView) site.show();
        if (web) return;
        for (int i = 0; i < messages.length(); i++) {
            JSONObject m = messages.optJSONObject(i);
            String role = m.optString("role");
            addMessage(role, role.equals("user") ? m.optString("content") : textOf(m.optJSONArray("content")));
        }
        if (!ready) {
            TextView help = Ui.text(home, home.getString(R.string.need_key), 16, Theme.soft);
            help.setPadding(0, Ui.dp(home, 8), 0, Ui.dp(home, 8));
            list.addView(help);
            list.addView(Ui.button(home, home.getString(R.string.open_claude_app), Theme.ink, this::openClaudeApp));
        }
        toEnd();
    }

    private void startOver() {
        if (running != null) return;
        if (usesSite()) {
            site.startOver();
            return;
        }
        messages = new JSONArray();
        file.delete();
        draw();
    }

    // ---------- Settings ----------
    private String model() {
        String saved = store.getString("model", Claude.MODELS[0]);
        return Arrays.asList(Claude.MODELS).contains(saved) ? saved : Claude.MODELS[0];
    }

    private void settings() {
        int now = Arrays.asList(Claude.MODELS).indexOf(model());
        Ui.Menu menu = new Ui.Menu(home);
        boolean key = Secret.has(home, Secret.CLAUDE);
        if (!key) menu.add(usesSite() ? R.string.use_app : R.string.use_site, () -> {
            store.edit().putBoolean("app", usesSite()).apply();
            draw();
        });
        else menu.add(home.getString(R.string.model) + ": " + Claude.MODEL_NAMES[now], () -> {
            Ui.Menu models = new Ui.Menu(home);
            for (int i = 0; i < Claude.MODELS.length; i++) {
                String id = Claude.MODELS[i];
                models.add(Claude.MODEL_NAMES[i], () -> store.edit().putString("model", id).apply());
            }
            models.show(home.getString(R.string.model));
        });
        menu.add(R.string.add_widget, () -> widgets.add(Pages.CLAUDE)).add(R.string.open_claude_app, this::openClaudeApp)
                .add(R.string.enter_key, this::enterKey).show(home.getString(R.string.claude));
    }

    private void enterKey() {
        Ui.ask(home, R.string.enter_key, home.getString(R.string.key_help), "", true, key -> {
            Secret.set(home, Secret.CLAUDE, key.isEmpty() ? null : key);
            draw();
        });
    }

    /** Without a key, the Claude app answers. That one uses your subscription. */
    private void askClaudeApp(String question) {
        boolean opened = Ui.open(home,
                new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(CLAUDE_APP).putExtra(Intent.EXTRA_TEXT, question),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new").buildUpon().appendQueryParameter("q", question).build()));
        if (opened) field.setText("");
    }

    private void openClaudeApp() {
        Intent app = home.getPackageManager().getLaunchIntentForPackage(CLAUDE_APP);
        Ui.open(home, app != null ? app : new Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new")));
    }

    // ---------- Keeping the conversation ----------
    private void load() {
        try {
            JSONObject saved = new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
            system = saved.getString("system");
            messages = saved.getJSONArray("messages");
        } catch (IOException | JSONException e) {
            messages = new JSONArray(); // none yet
        }
    }

    private void save() {
        String text;
        try {
            text = new JSONObject().put("system", system).put("messages", messages).toString();
        } catch (JSONException e) {
            return;
        }
        Ui.disk.execute(() -> {
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                out.write(text.getBytes(StandardCharsets.UTF_8));
                file.finishWrite(out);
            } catch (IOException e) {
                if (out != null) file.failWrite(out);
            }
        });
    }
}
