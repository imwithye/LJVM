package org.lucylang.ljvm.machine;

import org.lucylang.ljvm.value.BooleanValue;
import org.lucylang.ljvm.value.NumberValue;
import org.lucylang.ljvm.value.Value;

import java.util.Arrays;
import java.util.EmptyStackException;

/**
 * The machine's operand stack, used to pass arguments and return values.
 *
 * Like the registers, every entry has a tag (see Tag): numbers and booleans
 * are kept unboxed, so passing them to and from calls allocates nothing.
 * push(), pop() and peek() box and unbox as needed; the interpreter loop uses
 * the tag accessors directly. An unsynchronized array; java.util.Stack locks
 * on every operation.
 */
public final class ValueStack {
    private Value[] values = new Value[64];
    private byte[] tags = new byte[64];
    private double[] numbers = new double[64];
    private int size;

    private void grow() {
        int n = this.size * 2;
        this.values = Arrays.copyOf(this.values, n);
        this.tags = Arrays.copyOf(this.tags, n);
        this.numbers = Arrays.copyOf(this.numbers, n);
    }

    public void push(Value value) {
        if (value instanceof NumberValue) {
            this.pushNumber(((NumberValue) value).doubleValue());
        } else if (value instanceof BooleanValue) {
            this.pushTag(((BooleanValue) value).isTrue() ? Tag.TRUE : Tag.FALSE);
        } else {
            if (this.size == this.values.length) {
                this.grow();
            }
            this.values[this.size] = value;
            this.tags[this.size++] = Tag.REF;
        }
    }

    void pushNumber(double number) {
        if (this.size == this.values.length) {
            this.grow();
        }
        this.numbers[this.size] = number;
        this.tags[this.size++] = Tag.NUM;
    }

    /** Pushes a boolean, given as Tag.TRUE or Tag.FALSE. */
    void pushTag(byte tag) {
        if (this.size == this.values.length) {
            this.grow();
        }
        this.tags[this.size++] = tag;
    }

    public Value pop() {
        Value value = this.peek();
        this.drop();
        return value;
    }

    public Value peek() {
        if (this.size == 0) {
            throw new EmptyStackException();
        }
        int i = this.size - 1;
        switch (this.tags[i]) {
            case Tag.NUM:
                return new NumberValue(this.numbers[i]);
            case Tag.TRUE:
                return BooleanValue.TRUE;
            case Tag.FALSE:
                return BooleanValue.FALSE;
            default:
                return this.values[i];
        }
    }

    /** The top entry's tag; the stack must not be empty. */
    byte topTag() {
        if (this.size == 0) {
            throw new EmptyStackException();
        }
        return this.tags[this.size - 1];
    }

    /** The top entry's number, if its tag is NUM. */
    double topNumber() {
        return this.numbers[this.size - 1];
    }

    /** The top entry's Value, if its tag is REF. */
    Value topValue() {
        return this.values[this.size - 1];
    }

    /** Removes the top entry. */
    void drop() {
        if (this.size == 0) {
            throw new EmptyStackException();
        }
        this.values[--this.size] = null;
    }

    public int size() {
        return this.size;
    }
}
