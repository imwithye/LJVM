package org.lucylang.ljvm.type;

public class StringType extends Type {
    /** Shared instance; types carry no state. */
    public static final StringType INSTANCE = new StringType();

    @Override
    public boolean equals(Object type) {
        if (type instanceof StringType) {
            return true;
        }
        return false;
    }
}