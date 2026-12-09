package org.lucylang.ljvm.type;

public class BooleanType extends Type {
    /** Shared instance; types carry no state. */
    public static final BooleanType INSTANCE = new BooleanType();

    @Override
    public boolean equals(Object type) {
        if (type instanceof BooleanType) {
            return true;
        }
        return false;
    }
}
