package org.lucylang.ljvm.type;

public class NoneType extends Type {
    /** Shared instance; types carry no state. */
    public static final NoneType INSTANCE = new NoneType();

    @Override
    public boolean equals(Object type) {
        if (type instanceof NoneType) {
            return true;
        }
        return false;
    }
}
