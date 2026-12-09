package org.lucylang.ljvm.type;

public class NumberType extends Type {
    /** Shared instance; types carry no state. */
    public static final NumberType INSTANCE = new NumberType();

    @Override
    public boolean equals(Object type) {
        if (type instanceof NumberType) {
            return true;
        }
        return false;
    }
}
