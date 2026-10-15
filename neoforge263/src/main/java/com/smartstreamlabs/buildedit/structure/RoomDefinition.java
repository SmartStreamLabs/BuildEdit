package com.smartstreamlabs.buildedit.structure;
/** A planned room in local selection coordinates; geometry is derived only after graph validation. */
public record RoomDefinition(int id,int floor,int x,int z,int width,int depth,int height,RoomKind kind) { public enum RoomKind { ENTRANCE,HALL,BURIAL,CRYPT,CATACOMB,TREASURE,SECRET,STAIR } }
