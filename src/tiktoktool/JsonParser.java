package tiktoktool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lightweight recursive-descent RFC-8259 JSON parser using only Java 11+ standard library.
 */
public final class JsonParser {

    public static final int MAX_DEPTH = 512;

    private final String input;
    private final int length;
    private int pos;

    private JsonParser(String input) {
        this.input = input;
        this.length = input.length();
        this.pos = 0;
    }

    public static Object parse(String json) {
        if (json == null) {
            throw new IllegalArgumentException("JSON input must not be null.");
        }
        JsonParser parser = new JsonParser(json);
        parser.skipWhitespace();
        if (parser.pos >= parser.length) {
            throw new IllegalArgumentException("JSON input is empty.");
        }
        Object value = parser.parseValue(0);
        parser.skipWhitespace();
        if (parser.pos < parser.length) {
            throw new IllegalArgumentException(
                    "Unexpected trailing character '" + parser.input.charAt(parser.pos) + "' at position " + parser.pos);
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String json) {
        Object value = parse(json);
        if (!(value instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("Expected a JSON object at root.");
        }
        return (Map<String, Object>) value;
    }

    private Object parseValue(int depth) {
        skipWhitespace();
        if (pos >= length) {
            throw new IllegalArgumentException("Unexpected end of JSON at position " + pos);
        }
        char c = input.charAt(pos);
        switch (c) {
            case '{':
                return parseObjectValue(depth + 1);
            case '[':
                return parseArrayValue(depth + 1);
            case '"':
                return parseStringValue();
            case 't':
                return parseLiteral("true", Boolean.TRUE);
            case 'f':
                return parseLiteral("false", Boolean.FALSE);
            case 'n':
                return parseLiteral("null", null);
            default:
                if (c == '-' || (c >= '0' && c <= '9')) {
                    return parseNumberValue();
                }
                throw new IllegalArgumentException("Unexpected character '" + c + "' at position " + pos);
        }
    }

    private Map<String, Object> parseObjectValue(int nextDepth) {
        if (nextDepth > MAX_DEPTH) {
            throw new IllegalArgumentException("Maximum JSON nesting depth (" + MAX_DEPTH + ") exceeded.");
        }
        expect('{');
        Map<String, Object> map = new LinkedHashMap<>();
        skipWhitespace();
        if (pos < length && input.charAt(pos) == '}') {
            pos++;
            return map;
        }
        while (true) {
            skipWhitespace();
            if (pos >= length || input.charAt(pos) != '"') {
                throw new IllegalArgumentException("Expected object key string at position " + pos);
            }
            String key = parseStringValue();
            skipWhitespace();
            expect(':');
            Object val = parseValue(nextDepth);
            map.put(key, val);
            skipWhitespace();
            if (pos >= length) {
                throw new IllegalArgumentException("Unterminated JSON object at position " + pos);
            }
            char sep = input.charAt(pos);
            if (sep == '}') {
                pos++;
                return map;
            }
            if (sep != ',') {
                throw new IllegalArgumentException("Expected ',' or '}' in object at position " + pos);
            }
            pos++;
        }
    }

    private List<Object> parseArrayValue(int nextDepth) {
        if (nextDepth > MAX_DEPTH) {
            throw new IllegalArgumentException("Maximum JSON nesting depth (" + MAX_DEPTH + ") exceeded.");
        }
        expect('[');
        List<Object> list = new ArrayList<>();
        skipWhitespace();
        if (pos < length && input.charAt(pos) == ']') {
            pos++;
            return list;
        }
        while (true) {
            Object val = parseValue(nextDepth);
            list.add(val);
            skipWhitespace();
            if (pos >= length) {
                throw new IllegalArgumentException("Unterminated JSON array at position " + pos);
            }
            char sep = input.charAt(pos);
            if (sep == ']') {
                pos++;
                return list;
            }
            if (sep != ',') {
                throw new IllegalArgumentException("Expected ',' or ']' in array at position " + pos);
            }
            pos++;
        }
    }

    private String parseStringValue() {
        expect('"');
        StringBuilder sb = new StringBuilder();
        while (pos < length) {
            char c = input.charAt(pos++);
            if (c == '"') {
                return sb.toString();
            }
            if (c < 0x20) {
                throw new IllegalArgumentException("Unescaped control character in JSON string at position " + (pos - 1));
            }
            if (c == '\\') {
                if (pos >= length) {
                    throw new IllegalArgumentException("Unterminated escape sequence at position " + pos);
                }
                char esc = input.charAt(pos++);
                switch (esc) {
                    case '"':
                        sb.append('"');
                        break;
                    case '\\':
                        sb.append('\\');
                        break;
                    case '/':
                        sb.append('/');
                        break;
                    case 'b':
                        sb.append('\b');
                        break;
                    case 'f':
                        sb.append('\f');
                        break;
                    case 'n':
                        sb.append('\n');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    case 't':
                        sb.append('\t');
                        break;
                    case 'u':
                        sb.append(parseUnicodeEscape());
                        break;
                    default:
                        throw new IllegalArgumentException("Invalid escape '\\" + esc + "' at position " + (pos - 1));
                }
            } else {
                sb.append(c);
            }
        }
        throw new IllegalArgumentException("Unterminated JSON string.");
    }

    private char parseUnicodeEscape() {
        if (pos + 4 > length) {
            throw new IllegalArgumentException("Incomplete \\uXXXX escape at position " + pos);
        }
        int codeUnit = 0;
        for (int i = 0; i < 4; i++) {
            char h = input.charAt(pos++);
            int digit = Character.digit(h, 16);
            if (digit < 0) {
                throw new IllegalArgumentException("Invalid hex digit '" + h + "' in \\uXXXX escape at position " + (pos - 1));
            }
            codeUnit = (codeUnit << 4) | digit;
        }
        return (char) codeUnit;
    }

    private Number parseNumberValue() {
        int start = pos;
        if (pos < length && input.charAt(pos) == '-') {
            pos++;
        }
        if (pos >= length) {
            throw new IllegalArgumentException("Invalid number at position " + start);
        }
        char firstDigit = input.charAt(pos);
        if (firstDigit == '0') {
            pos++;
            if (pos < length && isDigit(input.charAt(pos))) {
                throw new IllegalArgumentException("Leading zero in JSON number at position " + start);
            }
        } else if (firstDigit >= '1' && firstDigit <= '9') {
            pos++;
            while (pos < length && isDigit(input.charAt(pos))) {
                pos++;
            }
        } else {
            throw new IllegalArgumentException("Invalid number at position " + start);
        }

        boolean isFloating = false;
        if (pos < length && input.charAt(pos) == '.') {
            isFloating = true;
            pos++;
            if (pos >= length || !isDigit(input.charAt(pos))) {
                throw new IllegalArgumentException("Expected digit after decimal point at position " + pos);
            }
            while (pos < length && isDigit(input.charAt(pos))) {
                pos++;
            }
        }

        if (pos < length && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
            isFloating = true;
            pos++;
            if (pos < length && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) {
                pos++;
            }
            if (pos >= length || !isDigit(input.charAt(pos))) {
                throw new IllegalArgumentException("Expected digit in exponent at position " + pos);
            }
            while (pos < length && isDigit(input.charAt(pos))) {
                pos++;
            }
        }

        String numText = input.substring(start, pos);
        if (isFloating) {
            try {
                return Double.valueOf(numText);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid floating-point number '" + numText + "'", ex);
            }
        }
        try {
            return Long.valueOf(numText);
        } catch (NumberFormatException overflow) {
            try {
                return Double.valueOf(numText);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid integer number '" + numText + "'", ex);
            }
        }
    }

    private Object parseLiteral(String literal, Object result) {
        if (!input.startsWith(literal, pos)) {
            throw new IllegalArgumentException("Invalid literal at position " + pos);
        }
        pos += literal.length();
        return result;
    }

    private void expect(char expected) {
        if (pos >= length || input.charAt(pos) != expected) {
            throw new IllegalArgumentException("Expected '" + expected + "' at position " + pos);
        }
        pos++;
    }

    private void skipWhitespace() {
        while (pos < length) {
            char c = input.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                pos++;
            } else {
                break;
            }
        }
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
