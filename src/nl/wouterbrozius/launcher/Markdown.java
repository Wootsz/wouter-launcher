package nl.wouterbrozius.launcher;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shows the Markdown that Claude mostly uses: headings, lists, bold, italic and code. */
final class Markdown {
    private static final Pattern INLINE = Pattern.compile("`([^`\n]+)`|\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*|(?<![*\\w])\\*(?=[^\\s*])([^*\n]+?)(?<=[^\\s*])\\*(?![*\\w])");
    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s+(.*)$"), BULLET = Pattern.compile("^(\\s*)[-*+]\\s+(.*)$");

    static CharSequence show(String text) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        boolean code = false;
        for (String line : text.split("\n", -1)) {
            if (line.trim().startsWith("```")) {
                code = !code;
                continue;
            }
            if (out.length() > 0) out.append('\n');
            int start = out.length();
            Matcher m;
            if (code) {
                out.append(line);
                style(out, start, new TypefaceSpan("monospace"));
                style(out, start, new RelativeSizeSpan(0.85f));
            } else if ((m = HEADING.matcher(line)).matches()) {
                inline(out, m.group(1));
                style(out, start, new StyleSpan(Typeface.BOLD));
            } else if ((m = BULLET.matcher(line)).matches()) {
                out.append(m.group(1)).append("•  ");
                inline(out, m.group(2));
            } else {
                inline(out, line);
            }
        }
        return out;
    }

    private static void inline(SpannableStringBuilder out, String line) {
        Matcher m = INLINE.matcher(line);
        int from = 0;
        while (m.find()) {
            out.append(line, from, m.start());
            int start = out.length();
            if (m.group(1) != null) {
                out.append(m.group(1));
                style(out, start, new TypefaceSpan("monospace"));
            } else if (m.group(2) != null) {
                inline(out, m.group(2));
                style(out, start, new StyleSpan(Typeface.BOLD));
            } else {
                out.append(m.group(3));
                style(out, start, new StyleSpan(Typeface.ITALIC));
            }
            from = m.end();
        }
        out.append(line, from, line.length());
    }

    private static void style(SpannableStringBuilder out, int from, Object style) {
        if (out.length() > from) out.setSpan(style, from, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private Markdown() {}
}
