package com.smartstreamlabs.buildedit.structure;
public enum StructureSize { SMALL(1), MEDIUM(2), LARGE(3), MASSIVE(4); private final int scale; StructureSize(int scale){this.scale=scale;} public int scale(){return scale;} }
