package dev.sieve.mcp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Typed access to a tool call's arguments, with messages a model can act on when one is wrong. */
final class Args {

    private final Map<String, Object> values;

    Args(Map<String, Object> values) {
        this.values = values == null ? Map.of() : values;
    }

    String required(String name) {
        return text(name)
                .orElseThrow(() -> new IllegalArgumentException("'" + name + "' is required"));
    }

    Optional<String> text(String name) {
        Object value = values.get(name);
        if (value == null) {
            return Optional.empty();
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? Optional.empty() : Optional.of(text);
    }

    List<String> list(String name) {
        Object value = values.get(name);
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> items) {
            for (Object item : items) {
                if (item != null && !String.valueOf(item).isBlank()) {
                    out.add(String.valueOf(item).trim());
                }
            }
        } else if (value != null && !String.valueOf(value).isBlank()) {
            out.add(String.valueOf(value).trim());
        }
        return out;
    }

    double number(String name, double fallback, double min, double max) {
        Object value = values.get(name);
        if (value == null) {
            return fallback;
        }
        double d;
        try {
            d = value instanceof Number n ? n.doubleValue() : Double.parseDouble(value.toString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + name + "' must be a number");
        }
        if (d < min || d > max) {
            throw new IllegalArgumentException(
                    "'" + name + "' must be between " + min + " and " + max);
        }
        return d;
    }

    int integer(String name, int fallback, int min, int max) {
        return (int) Math.round(number(name, fallback, min, max));
    }

    boolean flag(String name, boolean fallback) {
        Object value = values.get(name);
        if (value == null) {
            return fallback;
        }
        return value instanceof Boolean b ? b : Boolean.parseBoolean(value.toString());
    }

    @SuppressWarnings("unchecked")
    List<Map<String, Object>> objects(String name) {
        Object value = values.get(name);
        if (!(value instanceof List<?> items)) {
            throw new IllegalArgumentException("'" + name + "' must be a list of objects");
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException(
                        "Every item of '" + name + "' must be an object");
            }
            out.add((Map<String, Object>) map);
        }
        return out;
    }
}
