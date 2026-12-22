package mutestudio.mutestudio.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class UtilText {
    private static final LegacyComponentSerializer SERIALIZER = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private static final Pattern BRACKET_HEX = Pattern.compile("[<{]#([A-Fa-f0-9]{6})[>}]");
    private static final Pattern X_HEX = Pattern.compile("&x((?:&[A-Fa-f0-9]){6})");

    private UtilText() {
    }

    private static String normalize(String input) {
        String s = input.replace('§', '&');
        Matcher m = BRACKET_HEX.matcher(s);
        s = m.replaceAll("&#$1");
        Matcher x = X_HEX.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (x.find()) {
            String hex = x.group(1).replace("&", "");
            x.appendReplacement(sb, "&#" + hex);
        }
        x.appendTail(sb);
        return sb.toString();
    }

    public static Component color(String input) {
        if (input == null || input.isEmpty()) {
            return Component.empty();
        }
        return SERIALIZER.deserialize(normalize(input));
    }

    public static Component item(String input) {
        return color(input).decoration(TextDecoration.ITALIC, false);
    }

    public static List<Component> itemLines(List<String> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            out.add(item(line));
        }
        return out;
    }

    public static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    public static String apply(String text, Object... replacements) {
        if (text == null) {
            return "";
        }
        String result = text;
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            result = result.replace(String.valueOf(replacements[i]), String.valueOf(replacements[i + 1]));
        }
        return result;
    }

    public static List<String> apply(List<String> lines, Object... replacements) {
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            out.add(apply(line, replacements));
        }
        return out;
    }

    public static String formatDuration(long seconds) {
        if (seconds < 0) {
            seconds = 0;
        }
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        if (h > 0) {
            return String.format("%dч %02dм", h, m);
        }
        if (m > 0) {
            return String.format("%dм %02dс", m, s);
        }
        return s + "с";
    }

    public static String formatNumber(double value) {
        if (value == Math.floor(value)) {
            return String.valueOf((long) value);
        }
        return String.format(java.util.Locale.US, "%.1f", value);
    }
}
