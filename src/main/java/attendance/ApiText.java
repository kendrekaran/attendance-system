package attendance;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Small helpers for the JSON answers and the form text the page sends. */
public final class ApiText {
    private ApiText() {
    }

    /**
     * Parses {@code a=1&b=two} from a query string or a form body.
     * A space arrives as {@code +}, and other characters as {@code %XX}.
     */
    public static Map<String, String> parseForm(String text) {
        Map<String, String> values = new HashMap<>();
        if (text == null || text.isEmpty()) {
            return values;
        }
        for (String pair : text.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String key = equals < 0 ? pair : pair.substring(0, equals);
            String value = equals < 0 ? "" : pair.substring(equals + 1);
            try {
                values.put(URLDecoder.decode(key, StandardCharsets.UTF_8),
                        URLDecoder.decode(value, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException ex) {
                // Skip a pair with a broken % escape.
            }
        }
        return values;
    }

    /** A JSON string, with quotes, new lines, and {@code <>&} made safe. */
    public static String json(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '<' -> out.append("\\u003c");
                case '>' -> out.append("\\u003e");
                case '&' -> out.append("\\u0026");
                default -> {
                    if (c < 0x20 || c == '\u2028' || c == '\u2029') {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }

    /** Download name. Only letters, digits, and hyphens from the division are kept. */
    public static String exportFileName(String division) {
        if (division == null || division.equals("All")) {
            return "attendance.xlsx";
        }
        StringBuilder safe = new StringBuilder();
        for (char c : division.toCharArray()) {
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-') {
                safe.append(c);
            }
        }
        if (safe.length() == 0) {
            return "attendance.xlsx";
        }
        return "attendance-division-" + safe + ".xlsx";
    }
}
