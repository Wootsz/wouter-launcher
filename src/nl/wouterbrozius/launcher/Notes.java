package nl.wouterbrozius.launcher;

import android.content.Context;
import android.util.AtomicFile;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Your to-do lists and latest notes from the notes app. They are kept on the phone, so the page
 * shows at once and works offline; changes are sent when there is a connection.
 */
final class Notes {
    static final class Todo {
        String id, base; // the text as the server last had it
        long created;
        int pinned, rev;
        final List<TodoText.Change> changes = new ArrayList<>(); // not on the server yet
        final List<String> attempts = new ArrayList<>(); // sent, but no answer came

        String body() {
            String body = base;
            for (TodoText.Change c : changes) body = TodoText.apply(body, c);
            return body;
        }
        boolean unsent() { return !changes.isEmpty() || rev == 0; }
    }
    record Note(String id, String title, String snippet, boolean pinned) {}

    enum Status { OK, OFFLINE, ERROR }

    private static final ExecutorService net = Executors.newSingleThreadExecutor();

    private final AtomicFile file;
    private final Context context;
    private final Runnable changed;
    private final Runnable sync = this::sync;
    // Read and changed on the main thread and on `net`, always while holding `this`.
    private final List<Todo> todos = new ArrayList<>();
    private List<Note> notes = new ArrayList<>();
    private Status status = Status.OK;
    private long lastSync;

    Notes(Context context, Runnable changed) {
        this.context = context;
        this.changed = changed;
        file = new AtomicFile(new File(context.getFilesDir(), "notes.json"));
        load();
    }

    boolean connected() { return Secret.has(context, Secret.NOTES); }
    synchronized Status status() { return status; }
    synchronized List<Note> notes() { return notes; }
    synchronized List<Todo> todos() {
        List<Todo> list = new ArrayList<>(todos);
        list.sort((a, b) -> a.pinned != b.pinned ? b.pinned - a.pinned : Long.compare(a.created, b.created));
        return list;
    }

    // ---------- Changing ----------
    void change(Todo todo, String what, String text) {
        synchronized (this) {
            todo.changes.add(new TodoText.Change(what, text));
            save();
        }
        changed.run();
        syncSoon();
    }

    void newList(String title) {
        Todo todo = new Todo();
        todo.id = UUID.randomUUID().toString();
        todo.base = title;
        todo.created = System.currentTimeMillis();
        synchronized (this) {
            todos.add(todo);
            save();
        }
        changed.run();
        syncSoon();
    }

    private void syncSoon() {
        Ui.main.removeCallbacks(sync);
        Ui.main.postDelayed(sync, 800);
    }

    /** After connecting: forget how long ago the last look was. */
    void refresh(long unlessWithin) {
        synchronized (this) {
            if (System.currentTimeMillis() - lastSync < unlessWithin) return;
        }
        sync();
    }

    // ---------- Syncing ----------
    private void sync() {
        String key = Secret.get(context, Secret.NOTES);
        if (key == null) return;
        net.execute(() -> {
            Status result;
            try {
                List<Todo> waiting;
                synchronized (this) {
                    waiting = new ArrayList<>(todos);
                    waiting.removeIf(t -> !t.unsent());
                }
                for (Todo todo : waiting) push(key, todo);
                Answer answer = call(key, "GET", "", null);
                if (answer.status == 200) take(new JSONObject(answer.body));
                else if (answer.status == 401) Secret.set(context, Secret.NOTES, null); // disconnected in the notes app
                result = answer.status == 200 || answer.status == 401 ? Status.OK : Status.ERROR;
            } catch (IOException e) {
                result = Status.OFFLINE;
            } catch (JSONException e) {
                result = Status.ERROR;
            }
            synchronized (this) {
                status = result;
                if (result == Status.OK) lastSync = System.currentTimeMillis();
                save();
            }
            Ui.main.post(changed);
        });
    }

    private void push(String key, Todo todo) throws IOException, JSONException {
        for (int round = 0; round < 4; round++) {
            String body, op = UUID.randomUUID().toString();
            int sent;
            JSONObject message = new JSONObject();
            synchronized (this) {
                body = todo.body();
                sent = todo.changes.size();
                message.put("body", body).put("pinned", todo.pinned).put("created", todo.created).put("updated", System.currentTimeMillis())
                        .put("op", op).put("base", todo.rev).put("earlier", new JSONArray(todo.attempts));
                // Remember the attempt first. If the answer gets lost, the server can tell from
                // `earlier` that the version it has came from here.
                todo.attempts.add(op);
                if (todo.attempts.size() > 20) todo.attempts.remove(0);
                save();
            }
            Answer answer = call(key, "PUT", "/" + todo.id, message.toString());
            if (answer.status == 200) {
                synchronized (this) {
                    todo.base = body;
                    todo.rev = new JSONObject(answer.body).getInt("rev");
                    todo.changes.subList(0, sent).clear();
                    todo.attempts.clear();
                    save();
                    if (todo.changes.isEmpty()) return;
                }
            } else if (answer.status == 409) {
                // Changed elsewhere too: do the same changes on that version.
                JSONObject theirs = new JSONObject(answer.body).getJSONObject("note");
                synchronized (this) {
                    boolean gone = theirs.optInt("purged") != 0
                            || theirs.optLong("deleted") != 0 && todo.changes.stream().noneMatch(c -> c.what().equals(TodoText.ADD));
                    todo.base = theirs.getString("body");
                    todo.rev = theirs.getInt("rev");
                    todo.attempts.clear();
                    if (gone) {
                        todos.remove(todo);
                        save();
                        return;
                    }
                }
            } else if (answer.status == 401) {
                return; // sync() finds out next
            } else {
                throw new JSONException("Status " + answer.status);
            }
        }
    }

    private synchronized void take(JSONObject answer) throws JSONException {
        JSONArray lists = answer.getJSONArray("todos"), latest = answer.getJSONArray("notes");
        List<Todo> found = new ArrayList<>();
        for (int i = 0; i < lists.length(); i++) {
            JSONObject theirs = lists.getJSONObject(i);
            Todo todo = byId(theirs.getString("id"));
            if (todo == null) {
                todo = new Todo();
                todo.id = theirs.getString("id");
            }
            // With something unsent, sending it will sort out the difference.
            if (!todo.unsent() || todo.base == null) {
                todo.base = theirs.getString("body");
                todo.rev = theirs.getInt("rev");
                todo.pinned = theirs.optInt("pinned");
                todo.created = theirs.optLong("created");
            }
            found.add(todo);
        }
        for (Todo todo : todos) if (todo.unsent() && !found.contains(todo)) found.add(todo);
        todos.clear();
        todos.addAll(found);
        List<Note> list = new ArrayList<>();
        for (int i = 0; i < latest.length(); i++) {
            JSONObject n = latest.getJSONObject(i);
            list.add(new Note(n.getString("id"), n.optString("title"), n.optString("snippet"), n.optBoolean("pinned")));
        }
        notes = list;
    }

    private Todo byId(String id) {
        for (Todo todo : todos) if (todo.id.equals(id)) return todo;
        return null;
    }

    // ---------- Server ----------
    private record Answer(int status, String body) {}

    /** Is this key good? */
    static boolean works(String key) throws IOException {
        return call(key, "GET", "", null).status == 200;
    }

    private static Answer call(String key, String method, String path, String body) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(Config.NOTES + "launcher" + path).openConnection();
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(12000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Authorization", "Bearer " + key);
            if (body != null) {
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = connection.getResponseCode();
            try (InputStream in = status < 400 ? connection.getInputStream() : connection.getErrorStream()) {
                return new Answer(status, in == null ? "" : read(in));
            }
        } finally {
            connection.disconnect();
        }
    }

    static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        return out.toString("UTF-8");
    }

    // ---------- On the phone ----------
    private void load() {
        try {
            JSONObject saved = new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
            JSONArray lists = saved.getJSONArray("todos"), latest = saved.getJSONArray("notes");
            for (int i = 0; i < lists.length(); i++) {
                JSONObject t = lists.getJSONObject(i);
                Todo todo = new Todo();
                todo.id = t.getString("id");
                todo.base = t.getString("base");
                todo.created = t.getLong("created");
                todo.pinned = t.getInt("pinned");
                todo.rev = t.getInt("rev");
                JSONArray changes = t.getJSONArray("changes"), attempts = t.getJSONArray("attempts");
                for (int k = 0; k < changes.length(); k++) {
                    todo.changes.add(new TodoText.Change(changes.getJSONArray(k).getString(0), changes.getJSONArray(k).getString(1)));
                }
                for (int k = 0; k < attempts.length(); k++) todo.attempts.add(attempts.getString(k));
                todos.add(todo);
            }
            for (int i = 0; i < latest.length(); i++) {
                JSONArray n = latest.getJSONArray(i);
                notes.add(new Note(n.getString(0), n.getString(1), n.getString(2), n.getBoolean(3)));
            }
        } catch (IOException | JSONException e) {
            // Nothing saved yet.
        }
    }

    private synchronized void save() {
        FileOutputStream out = null;
        try {
            JSONArray lists = new JSONArray(), latest = new JSONArray();
            for (Todo t : todos) {
                JSONArray changes = new JSONArray();
                for (TodoText.Change c : t.changes) changes.put(new JSONArray().put(c.what()).put(c.text()));
                lists.put(new JSONObject().put("id", t.id).put("base", t.base).put("created", t.created).put("pinned", t.pinned)
                        .put("rev", t.rev).put("changes", changes).put("attempts", new JSONArray(t.attempts)));
            }
            for (Note n : notes) latest.put(new JSONArray().put(n.id).put(n.title).put(n.snippet).put(n.pinned));
            out = file.startWrite();
            out.write(new JSONObject().put("todos", lists).put("notes", latest).toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (IOException | JSONException e) {
            if (out != null) file.failWrite(out);
        }
    }
}
