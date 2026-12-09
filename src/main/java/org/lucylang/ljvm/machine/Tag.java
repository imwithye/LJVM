package org.lucylang.ljvm.machine;

/**
 * What a register slot holds. Numbers and booleans live unboxed (a number in
 * the machine's double array), so arithmetic and comparisons allocate
 * nothing; everything else is a Value reference.
 */
final class Tag {
    /** Never written in this call; reads as None. */
    static final byte EMPTY = 0;
    /** A Value in the reference array. */
    static final byte REF = 1;
    /** A number in the double array. */
    static final byte NUM = 2;
    static final byte TRUE = 3;
    static final byte FALSE = 4;

    private Tag() {
    }
}
