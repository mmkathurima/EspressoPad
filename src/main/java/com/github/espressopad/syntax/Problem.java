package com.github.espressopad.syntax;

import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;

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
    public boolean equals(Object o) {
        return EqualsBuilder.reflectionEquals(this, o);
    }

    @Override
    public int hashCode() {
        return HashCodeBuilder.reflectionHashCode(17, 37, this);
    }

    @Override
    public String toString() {
        return String.format("%d+%d %s", this.offset, this.length, this.message);
    }


}
