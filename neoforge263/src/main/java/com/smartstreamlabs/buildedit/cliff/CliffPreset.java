package com.smartstreamlabs.buildedit.cliff;
public enum CliffPreset { NATURAL("Natural Rock"), MOUNTAIN("Mountain"), CANYON("Canyon"), COASTAL("Coastal"), MOSSY("Mossy"), BADLANDS("Badlands"); private final String label; CliffPreset(String label){this.label=label;} public String label(){return label;} }
