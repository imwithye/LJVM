package org.lucylang.ljvm.type;

public class ArrayType extends Type {
    /** Shared instance; types carry no state. */
    public static final ArrayType INSTANCE = new ArrayType();

    @Override
    public boolean equals(Object type) {
        if (type instanceof ArrayType) {
            return true;
        }
        return false;
    }
}
