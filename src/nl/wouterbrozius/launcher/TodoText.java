package nl.wouterbrozius.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A to-do list is a note: its title, then lines like "- [ ] milk". This reads and changes that
 * text. No Android in here, so test/ can run it on the computer.
 */
final class TodoText {
    /** One change. Kept until the server has it, and done again on a newer text if needed. */
    record Change(String what, String text) {}
    record Item(String text, boolean done) {}

    static final String TICK = "tick", UNTICK = "untick", ADD = "add", REMOVE = "remove", REMOVE_DONE = "remove-done", CLEAR = "clear";

    private static final Pattern TASK = Pattern.compile("^(\\s*(?:[-*+]|\\d+[.)])\\s+\\[)([ xX])(\\]\\s+)(.*?)\\s*$");

    static String title(String body) {
        for (String line : body.split("\n")) {
            if (TASK.matcher(line).matches()) return "";
            String text = line.replaceFirst("^\\s*#{1,6}\\s+", "").trim();
            if (!text.isEmpty()) return text;
        }
        return "";
    }

    static List<Item> items(String body) {
        List<Item> items = new ArrayList<>();
        for (String line : body.split("\n")) {
            Matcher m = TASK.matcher(line);
            if (m.matches()) items.add(new Item(m.group(4), !m.group(2).equals(" ")));
        }
        return items;
    }

    static String apply(String body, Change change) {
        List<String> lines = new ArrayList<>(List.of(body.split("\n", -1)));
        if (change.what.equals(ADD)) {
            int at = -1;
            for (int i = 0; i < lines.size(); i++) if (TASK.matcher(lines.get(i)).matches()) at = i;
            if (at < 0) { // the first item: below the text, not after empty lines
                at = lines.size() - 1;
                while (at > 0 && lines.get(at).trim().isEmpty()) at--;
            }
            lines.add(at + 1, "- [ ] " + change.text.replaceAll("\\s+", " ").trim());
            return String.join("\n", lines);
        }
        if (change.what.equals(REMOVE) || change.what.equals(REMOVE_DONE)) {
            // Two items can have the same text: take the one that is ticked, or not, as it was on screen.
            int at = -1;
            for (int i = lines.size() - 1; i >= 0; i--) {
                Matcher m = TASK.matcher(lines.get(i));
                if (!m.matches() || !m.group(4).equals(change.text)) continue;
                boolean same = m.group(2).equals(" ") == change.what.equals(REMOVE);
                boolean found = at >= 0 && TASK.matcher(lines.get(at)).replaceFirst("$2").equals(" ") == change.what.equals(REMOVE);
                if (same || !found) at = i;
            }
            if (at >= 0) lines.remove(at);
            return String.join("\n", lines);
        }
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = TASK.matcher(lines.get(i));
            if (!m.matches()) continue;
            boolean done = !m.group(2).equals(" ");
            if (change.what.equals(CLEAR)) {
                if (done) lines.remove(i--);
                continue;
            }
            if (!m.group(4).equals(change.text)) continue;
            // Two items can have the same text: take the first that isn't like this yet.
            if (done == change.what.equals(TICK)) continue;
            else lines.set(i, m.group(1) + (done ? " " : "x") + m.group(3) + m.group(4));
            break;
        }
        return String.join("\n", lines);
    }

    private TodoText() {}
}
