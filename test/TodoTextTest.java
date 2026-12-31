package nl.wouterbrozius.launcher;

import java.util.List;
import nl.wouterbrozius.launcher.TodoText.Change;
import nl.wouterbrozius.launcher.TodoText.Item;

/** Runs on the computer: npm test */
public class TodoTextTest {
    private static int failed;

    private static void same(Object found, Object wanted, String what) {
        if (wanted.equals(found)) return;
        failed++;
        System.err.println("FAILED " + what + "\n  wanted: " + wanted + "\n  found:  " + found);
    }

    private static String apply(String body, String what, String text) { return TodoText.apply(body, new Change(what, text)); }

    public static void main(String[] args) {
        String list = "# Shop\n- [ ] milk\n- [x] bread\n\nnot a task";
        same(TodoText.title(list), "Shop", "title without #");
        same(TodoText.title("- [ ] a"), "", "a task is no title");
        same(TodoText.title(""), "", "empty");
        same(TodoText.items(list), List.of(new Item("milk", false), new Item("bread", true)), "items");
        same(apply(list, "tick", "milk"), "# Shop\n- [x] milk\n- [x] bread\n\nnot a task", "tick");
        same(apply(list, "tick", "bread"), list, "ticking twice changes nothing");
        same(apply(list, "untick", "bread"), "# Shop\n- [ ] milk\n- [ ] bread\n\nnot a task", "untick");
        same(apply(list, "add", " eggs\nham "), "# Shop\n- [ ] milk\n- [x] bread\n- [ ] eggs ham\n\nnot a task", "add after the last task");
        same(apply("Shop", "add", "eggs"), "Shop\n- [ ] eggs", "first item");
        same(apply("Shop\n\n", "add", "eggs"), "Shop\n- [ ] eggs\n\n", "first item before empty lines");
        same(apply(list, "remove", "milk"), "# Shop\n- [x] bread\n\nnot a task", "remove");
        same(apply(list, "remove", "gone"), list, "removing what is no longer there");
        same(apply("- [ ] a\n- [x] a", "remove-done", "a"), "- [ ] a", "remove the ticked one of two");
        same(apply("- [x] a\n- [ ] a", "remove", "a"), "- [x] a", "remove the open one of two");
        same(apply("- [ ] a\n- [ ] a\n- [x] a", "remove", "a"), "- [ ] a\n- [x] a", "remove one of two open ones");
        same(apply("- [x] a", "remove", "a"), "", "remove what was ticked elsewhere meanwhile");
        same(apply(list, "clear", ""), "# Shop\n- [ ] milk\n\nnot a task", "clear ticked");
        same(apply("- [ ] a\n- [ ] a", "tick", "a"), "- [x] a\n- [ ] a", "same text twice");
        same(apply("- [x] a\n- [ ] a", "tick", "a"), "- [x] a\n- [x] a", "same text twice, the other one");
        same(apply("1. [ ] a $1 \\", "tick", "a $1 \\"), "1. [x] a $1 \\", "special characters");
        if (failed > 0) System.exit(1);
        System.out.println("All tests passed");
    }
}
