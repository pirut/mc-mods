package io.github.pirut.clamorworks.core.drone;

/** What a place is to the drones. The first four are the tags a player sticks on a chest. */
public enum Role {
    /** Drones may take from it. */
    SUPPLY("supply"),
    /** Drones keep the chosen amounts in it. */
    REQUEST("request"),
    /** Takes in what is left over or taken down, and gives it out again. */
    STORE("store"),
    /** Kept stocked like REQUEST, but after all of those; gives only to players and builders. */
    BUFFER("buffer"),
    /** Somebody with a radio: first in line. */
    PLAYER("player");

    public final String id;

    Role(String id) {
        this.id = id;
    }

    /** Whether it asks for amounts. */
    public boolean wants() {
        return this == REQUEST || this == BUFFER || this == PLAYER;
    }

    /** Whether drones take from it. */
    public boolean gives() {
        return this == SUPPLY || this == STORE || this == BUFFER;
    }

    /** Place in the queue: 0 is served first. */
    int rank() {
        return switch (this) {
            case PLAYER -> 0;
            case REQUEST -> 1;
            case BUFFER -> 2;
            default -> 3;
        };
    }

    /** SUPPLY for anything unknown. */
    public static Role byId(String id) {
        for (Role r : values()) if (r.id.equals(id)) return r;
        return SUPPLY;
    }
}
