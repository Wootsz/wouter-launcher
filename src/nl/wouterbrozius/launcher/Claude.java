package nl.wouterbrozius.launcher;

import android.util.SparseArray;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * One question to Claude (Messages API), with the answer coming in piece by piece.
 * Talks HTTP itself: the official library would make this app about a hundred times larger.
 */
final class Claude {
    static final String[] MODELS = { "claude-opus-5-6", "claude-sonnet-5-6", "claude-haiku-5-5" };
    static final String[] MODEL_NAMES = { "Opus 5.6", "Sonnet 5.6", "Haiku 5.5" };

    enum End { DONE, CUT_OFF, REFUSED, BAD_KEY, OFFLINE, ERROR, STOPPED }

    /** Called on the main thread. */
    interface Listener {
        void onText(String soFar);
        /** content: what to add to the conversation; null unless there is an answer to keep. */
        void onEnd(End end, JSONArray content, String problem);
    }

    private final Listener listener;
    private volatile HttpURLConnection connection;
    private volatile boolean stopped;
    private long lastShown;

    // The answer so far: blocks as the server started them, and the text that was added since.
    private final SparseArray<JSONObject> blocks = new SparseArray<>();
    private final SparseArray<StringBuilder> texts = new SparseArray<>();
    private String signature = "", stopReason, problem;
    private boolean finished;

    Claude(Listener listener) { this.listener = listener; }

    void ask(String key, String model, String system, JSONArray messages) {
        String request;
        boolean fallback = !model.contains("haiku"); // has no fallback model
        try {
            JSONObject body = new JSONObject().put("model", model).put("max_tokens", 64000).put("stream", true).put("system", system)
                    .put("output_config", new JSONObject().put("effort", "medium"))
                    .put("cache_control", new JSONObject().put("type", "ephemeral")).put("messages", messages);
            // If a safety check declines a question by mistake, another model answers it.
            if (fallback) body.put("fallbacks", "default");
            request = body.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        new Thread(() -> {
            End end;
            try {
                end = run(key, request, fallback);
            } catch (IOException e) {
                end = End.OFFLINE;
            } catch (JSONException e) {
                end = End.ERROR;
                problem = e.getMessage();
            }
            if (stopped) end = End.STOPPED;
            End result = end;
            JSONArray content = content(result);
            Ui.main.post(() -> listener.onEnd(result, content, problem));
        }).start();
    }

    void stop() {
        stopped = true;
        HttpURLConnection c = connection;
        if (c != null) new Thread(c::disconnect).start(); // closing is network use too
    }

    private End run(String key, String request, boolean fallback) throws IOException, JSONException {
        HttpURLConnection c = (HttpURLConnection) new URL(Config.CLAUDE).openConnection();
        connection = c;
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(120000); // the server sends a sign of life while Claude thinks
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Accept", "text/event-stream");
            c.setRequestProperty("anthropic-version", "2026-10-21");
            c.setRequestProperty("x-api-key", key);
            if (fallback) c.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01");
            if (stopped) return End.STOPPED;
            try (OutputStream out = c.getOutputStream()) {
                out.write(request.getBytes(StandardCharsets.UTF_8));
            }
            int status = c.getResponseCode();
            if (status != 200) {
                try (InputStream in = c.getErrorStream()) {
                    problem = messageIn(in == null ? "" : Notes.read(in), status);
                }
                return status == 401 ? End.BAD_KEY : End.ERROR;
            }
            try (BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; !finished && (line = in.readLine()) != null; ) {
                    if (line.startsWith("data:")) event(new JSONObject(line.substring(5)));
                }
            }
            if (problem != null) return End.ERROR;
            if (!finished) return End.OFFLINE; // the connection dropped halfway
            return switch (String.valueOf(stopReason)) {
                case "refusal" -> End.REFUSED;
                case "max_tokens", "model_context_window_exceeded" -> End.CUT_OFF;
                default -> End.DONE;
            };
        } finally {
            c.disconnect();
        }
    }

    private static String messageIn(String body, int status) {
        try {
            return new JSONObject(body).getJSONObject("error").getString("message");
        } catch (JSONException e) {
            return "HTTP " + status;
        }
    }

    private void event(JSONObject e) throws JSONException {
        int index = e.optInt("index");
        switch (e.optString("type")) {
            case "content_block_start" -> {
                JSONObject block = e.getJSONObject("content_block");
                blocks.put(index, block);
                texts.put(index, new StringBuilder(block.optString(block.optString("type"))));
                signature = block.optString("signature");
            }
            case "content_block_delta" -> {
                JSONObject delta = e.getJSONObject("delta");
                switch (delta.optString("type")) {
                    case "text_delta" -> {
                        texts.get(index).append(delta.getString("text"));
                        // Drawing every few letters separately would only cost time.
                        long now = System.currentTimeMillis();
                        if (now - lastShown > 60) {
                            lastShown = now;
                            String soFar = text();
                            Ui.main.post(() -> listener.onText(soFar));
                        }
                    }
                    case "thinking_delta" -> texts.get(index).append(delta.getString("thinking"));
                    case "signature_delta" -> signature += delta.getString("signature");
                    default -> { }
                }
            }
            case "content_block_stop" -> {
                JSONObject block = blocks.get(index);
                String type = block.optString("type");
                if (type.equals("text") || type.equals("thinking")) block.put(type, texts.get(index).toString());
                if (type.equals("thinking")) block.put("signature", signature);
            }
            case "message_delta" -> stopReason = e.getJSONObject("delta").optString("stop_reason");
            case "message_stop" -> finished = true;
            case "error" -> {
                problem = e.getJSONObject("error").optString("message");
                finished = true;
            }
            default -> { }
        }
    }

    private String text() {
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.valueAt(i).optString("type").equals("text")) all.append(texts.valueAt(i));
        }
        return all.toString();
    }

    /** What to send back with the next question. Claude's thinking has to go back exactly as it came. */
    private JSONArray content(End end) {
        if (text().trim().isEmpty()) return null;
        try {
            // Stopped halfway: only the text is complete enough to keep.
            if (end == End.STOPPED) return new JSONArray().put(new JSONObject().put("type", "text").put("text", text()));
        } catch (JSONException e) {
            return null;
        }
        if (end != End.DONE && end != End.CUT_OFF) return null;
        int switched = -1; // another model took over here; the thinking before it is of no use to that one
        for (int i = 0; i < blocks.size(); i++) if (blocks.valueAt(i).optString("type").equals("fallback")) switched = i;
        JSONArray content = new JSONArray();
        for (int i = 0; i < blocks.size(); i++) {
            JSONObject block = blocks.valueAt(i);
            String type = block.optString("type");
            if (type.equals("text") && block.optString("text").isEmpty()) continue;
            if (i < switched && type.endsWith("thinking")) continue;
            content.put(block);
        }
        return content;
    }
}
