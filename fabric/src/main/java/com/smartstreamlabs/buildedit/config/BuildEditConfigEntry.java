package com.smartstreamlabs.buildedit.config;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Loader-neutral configuration metadata used by the shared BuildEdit configuration screen. */
public final class BuildEditConfigEntry<T> {
    public enum Type { BOOLEAN, INTEGER, DECIMAL, TEXT, CHOICE }

    private final String id;
    private final BuildEditConfigCategory category;
    private final Type type;
    private final Supplier<T> getter;
    private final Consumer<T> setter;
    private final T defaultValue;
    private final Number minimum;
    private final Number maximum;
    private final List<String> allowedValues;

    private BuildEditConfigEntry(String id, BuildEditConfigCategory category, Type type,
                                 Supplier<T> getter, Consumer<T> setter, T defaultValue,
                                 Number minimum, Number maximum, List<String> allowedValues) {
        this.id = Objects.requireNonNull(id);
        this.category = Objects.requireNonNull(category);
        this.type = Objects.requireNonNull(type);
        this.getter = Objects.requireNonNull(getter);
        this.setter = Objects.requireNonNull(setter);
        this.defaultValue = Objects.requireNonNull(defaultValue);
        this.minimum = minimum;
        this.maximum = maximum;
        this.allowedValues = List.copyOf(allowedValues);
    }

    public static BuildEditConfigEntry<Boolean> bool(String id, BuildEditConfigCategory category,
                                                       boolean defaultValue, Supplier<Boolean> getter,
                                                       Consumer<Boolean> setter) {
        return new BuildEditConfigEntry<>(id, category, Type.BOOLEAN, getter, setter, defaultValue,
                null, null, List.of());
    }

    public static BuildEditConfigEntry<Integer> integer(String id, BuildEditConfigCategory category,
                                                         int defaultValue, int minimum, int maximum,
                                                         Supplier<Integer> getter, Consumer<Integer> setter) {
        return new BuildEditConfigEntry<>(id, category, Type.INTEGER, getter, setter, defaultValue,
                minimum, maximum, List.of());
    }

    public static BuildEditConfigEntry<Double> decimal(String id, BuildEditConfigCategory category,
                                                        double defaultValue, double minimum, double maximum,
                                                        Supplier<Double> getter, Consumer<Double> setter) {
        return new BuildEditConfigEntry<>(id, category, Type.DECIMAL, getter, setter, defaultValue,
                minimum, maximum, List.of());
    }

    public static BuildEditConfigEntry<String> text(String id, BuildEditConfigCategory category,
                                                     String defaultValue, Supplier<String> getter,
                                                     Consumer<String> setter) {
        return new BuildEditConfigEntry<>(id, category, Type.TEXT, getter, setter, defaultValue,
                null, null, List.of());
    }

    public static BuildEditConfigEntry<String> choice(String id, BuildEditConfigCategory category,
                                                       String defaultValue, Supplier<String> getter,
                                                       Consumer<String> setter, String... allowedValues) {
        return new BuildEditConfigEntry<>(id, category, Type.CHOICE, getter, setter, defaultValue,
                null, null, Arrays.asList(allowedValues));
    }

    public String id() { return id; }
    public BuildEditConfigCategory category() { return category; }
    public Type type() { return type; }
    public Number minimum() { return minimum; }
    public Number maximum() { return maximum; }
    public List<String> allowedValues() { return allowedValues; }
    public List<String> path() { return List.of(id.split("\\.")); }
    public String valueAsString() { return String.valueOf(getter.get()); }
    public String defaultValueAsString() { return String.valueOf(defaultValue); }

    public String validate(String serialized) {
        if (serialized == null) return "Value is required.";
        try {
            return switch (type) {
                case BOOLEAN -> isBoolean(serialized) ? null : "Expected true or false.";
                case INTEGER -> inRange(Integer.parseInt(serialized.trim())) ? null : rangeMessage();
                case DECIMAL -> {
                    double value = Double.parseDouble(serialized.trim());
                    yield Double.isFinite(value) && inRange(value) ? null : rangeMessage();
                }
                case TEXT -> null;
                case CHOICE -> allowedValues.stream().anyMatch(value -> value.equalsIgnoreCase(serialized.trim()))
                        ? null : "Allowed values: " + String.join(", ", allowedValues) + ".";
            };
        } catch (NumberFormatException exception) {
            return type == Type.INTEGER ? "Expected a whole number." : "Expected a decimal number.";
        }
    }

    @SuppressWarnings("unchecked")
    public void setSerialized(String serialized) {
        String error = validate(serialized);
        if (error != null) throw new IllegalArgumentException(error);
        Object parsed = switch (type) {
            case BOOLEAN -> Boolean.parseBoolean(serialized.trim());
            case INTEGER -> Integer.parseInt(serialized.trim());
            case DECIMAL -> Double.parseDouble(serialized.trim());
            case TEXT -> serialized;
            case CHOICE -> allowedValues.stream().filter(value -> value.equalsIgnoreCase(serialized.trim()))
                    .findFirst().orElse(serialized.trim());
        };
        setter.accept((T) parsed);
    }

    public void resetToDefault() { setter.accept(defaultValue); }

    private boolean inRange(double value) {
        return minimum == null || value >= minimum.doubleValue() && value <= maximum.doubleValue();
    }

    private String rangeMessage() { return "Valid range: " + minimum + " to " + maximum + "."; }

    private static boolean isBoolean(String value) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return "true".equals(normalized) || "false".equals(normalized);
    }
}
