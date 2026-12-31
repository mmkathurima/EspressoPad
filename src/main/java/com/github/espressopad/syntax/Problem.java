package com.github.espressopad.syntax;

/** A syntax problem at a position in the editor text. */
public final class Problem {
    private final int offset;
    private final int length;
    private final String message;

    public Problem(int offset, int length, String message) {
        this.offset = offset;
        this.length = length;
        this.message = message;
    }

    public int offset() {
        return this.offset;
    }

    public int length() {
        return this.length;
    }

    public String message() {
        return this.message;
    }

    @Override
    public String toString() {
        return this.offset + "+" + this.length + " " + this.message;
    }
}
