package org.lucylang.ljvm.machine;

import org.lucylang.ljvm.value.Value;

import java.util.Arrays;
import java.util.EmptyStackException;

/**
 * The machine's operand stack, used to pass arguments and return values.
 * An unsynchronized array; java.util.Stack locks on every operation.
 */
public final class ValueStack {
    private Value[] values = new Value[64];
    private int size;

    public void push(Value value) {
        if (this.size == this.values.length) {
            this.values = Arrays.copyOf(this.values, this.size * 2);
        }
        this.values[this.size++] = value;
    }

    public Value pop() {
        if (this.size == 0) {
            throw new EmptyStackException();
        }
        Value value = this.values[--this.size];
        this.values[this.size] = null;
        return value;
    }

    public Value peek() {
        if (this.size == 0) {
            throw new EmptyStackException();
        }
        return this.values[this.size - 1];
    }

    public int size() {
        return this.size;
    }
}
