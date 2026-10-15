package com.smartstreamlabs.buildedit.config;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Typed metadata and validation for one existing Forge configuration value. */
public final class BuildEditConfigEntry<T> {
    public enum Type {
        BOOLEAN,
        INTEGER,
        DECIMAL,
        TEXT,
        CHOICE
    }

    private final String id;
    private final BuildEditConfigCategory category;
    private final Type type;
    private final ForgeConfigSpec.ConfigValue<T> value;
    private final Number minimum;
    private final Number maximum;
    private final List<String> allowedValues;

    private BuildEditConfigEntry(String id, BuildEditConfigCategory category, Type type,
                                 ForgeConfigSpec.ConfigValue<T> value, Number minimum, Number maximum,
                                 List<String> allowedValues) {
        this.id = Objects.requireNonNull(id);
        this.category = Objects.requireNonNull(category);
        this.type = Objects.requireNonNull(type);
        this.value = Objects.requireNonNull(value);
        this.minimum = minimum;
        this.maximum = maximum;
        this.allowedValues = List.copyOf(allowedValues);
    }

    public static BuildEditConfigEntry<Boolean> bool(String id, BuildEditConfigCategory category,
                                                      ForgeConfigSpec.BooleanValue value) {
        return new BuildEditConfigEntry<>(id, category, Type.BOOLEAN, value, null, null, List.of());
    }

    public static BuildEditConfigEntry<Integer> integer(String id, BuildEditConfigCategory category,
                                                         ForgeConfigSpec.IntValue value, int minimum, int maximum) {
        return new BuildEditConfigEntry<>(id, category, Type.INTEGER, value, minimum, maximum, List.of());
    }

    public static BuildEditConfigEntry<Double> decimal(String id, BuildEditConfigCategory category,
                                                        ForgeConfigSpec.DoubleValue value, double minimum, double maximum) {
        return new BuildEditConfigEntry<>(id, category, Type.DECIMAL, value, minimum, maximum, List.of());
    }

    public static BuildEditConfigEntry<String> text(String id, BuildEditConfigCategory category,
                                                     ForgeConfigSpec.ConfigValue<String> value) {
        return new BuildEditConfigEntry<>(id, category, Type.TEXT, value, null, null, List.of());
    }

    public static BuildEditConfigEntry<String> choice(String id, BuildEditConfigCategory category,
                                                       ForgeConfigSpec.ConfigValue<String> value,
                                                       String... allowedValues) {
        return new BuildEditConfigEntry<>(id, category, Type.CHOICE, value, null, null, List.of(allowedValues));
    }

    public String id() {
        return id;
    }

    public BuildEditConfigCategory category() {
        return category;
    }

    public Type type() {
        return type;
    }

    public Number minimum() {
        return minimum;
    }

    public Number maximum() {
        return maximum;
    }

    public List<String> allowedValues() {
        return allowedValues;
    }

    public List<String> path() {
        return value.getPath();
    }

    public String valueAsString() {
        return serialize(value.get());
    }

    public String defaultValueAsString() {
        return serialize(value.getDefault());
    }

    public String validate(String serialized) {
        if (serialized == null) {
            return "Value is required.";
        }
        try {
            return switch (type) {
                case BOOLEAN -> isBoolean(serialized) ? null : "Expected true or false.";
                case INTEGER -> validateInteger(serialized);
                case DECIMAL -> validateDecimal(serialized);
                case TEXT -> null;
                case CHOICE -> validateChoice(serialized);
            };
        } catch (NumberFormatException exception) {
            return type == Type.INTEGER ? "Expected a whole number." : "Expected a decimal number.";
        }
    }

    public void setSerialized(String serialized) {
        String error = validate(serialized);
        if (error != null) {
            throw new IllegalArgumentException(error);
        }
        value.set(parse(serialized));
    }

    public void resetToDefault() {
        value.set(value.getDefault());
    }

    private String validateInteger(String serialized) {
        int parsed = Integer.parseInt(serialized.trim());
        if (parsed < minimum.intValue() || parsed > maximum.intValue()) {
            return rangeMessage();
        }
        return null;
    }

    private String validateDecimal(String serialized) {
        double parsed = Double.parseDouble(serialized.trim());
        if (!Double.isFinite(parsed) || parsed < minimum.doubleValue() || parsed > maximum.doubleValue()) {
            return rangeMessage();
        }
        return null;
    }

    private String validateChoice(String serialized) {
        for (String allowed : allowedValues) {
            if (allowed.equalsIgnoreCase(serialized.trim())) {
                return null;
            }
        }
        return "Allowed values: " + String.join(", ", allowedValues) + ".";
    }

    @SuppressWarnings("unchecked")
    private T parse(String serialized) {
        return (T) switch (type) {
            case BOOLEAN -> Boolean.parseBoolean(serialized.trim());
            case INTEGER -> Integer.parseInt(serialized.trim());
            case DECIMAL -> Double.parseDouble(serialized.trim());
            case TEXT -> serialized;
            case CHOICE -> normalizedChoice(serialized);
        };
    }

    private String normalizedChoice(String serialized) {
        for (String allowed : allowedValues) {
            if (allowed.equalsIgnoreCase(serialized.trim())) {
                return allowed;
            }
        }
        return serialized;
    }

    private String rangeMessage() {
        return "Valid range: " + minimum + " to " + maximum + ".";
    }

    private static boolean isBoolean(String value) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return "true".equals(normalized) || "false".equals(normalized);
    }

    private static String serialize(Object value) {
        return String.valueOf(value);
    }
}
