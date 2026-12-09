package org.lucylang.ljvm.value;

import org.lucylang.ljvm.type.NumberType;
import org.lucylang.ljvm.type.Type;
import org.lucylang.ljvm.type.TypeUnmatchedException;

public class NumberValue extends Value {
    private NumberType type;
    private final double value;

    public NumberValue() {
        this(0);
    }

    public NumberValue(Integer value) {
        this.type = NumberType.INSTANCE;
        this.value = value.doubleValue();
    }

    public NumberValue(Double value) {
        this(value.doubleValue());
    }

    public NumberValue(double value) {
        this.type = NumberType.INSTANCE;
        this.value = value;
    }

    /**
     * @return the number without boxing
     */
    public double doubleValue() {
        return this.value;
    }

    // Comparison semantics shared by the methods below and the machine's
    // fast paths. They first compare the values truncated to int, then the
    // doubles (Double.compare / Double.equals), as Lucy always has.

    public static boolean equal(double x, double y) {
        return (int) x == (int) y || Double.doubleToLongBits(x) == Double.doubleToLongBits(y);
    }

    public static boolean less(double x, double y) {
        return (int) x < (int) y || Double.compare(x, y) < 0;
    }

    public static boolean greater(double x, double y) {
        return (int) x > (int) y || Double.compare(x, y) > 0;
    }

    public static boolean lessOrEqual(double x, double y) {
        return (int) x <= (int) y || Double.compare(x, y) <= 0;
    }

    public static boolean greaterOrEqual(double x, double y) {
        return (int) x >= (int) y || Double.compare(x, y) >= 0;
    }

    @Override
    public Type getType() {
        return this.type;
    }

    @Override
    public Integer intValue() {
        return (int) this.value;
    }

    @Override
    public Double floatValue() {
        return this.value;
    }

    @Override
    public String stringValue() {
        if (Double.doubleToLongBits(this.value) == Double.doubleToLongBits((int) this.value)) {
            return Integer.toString((int) this.value);
        } else {
            return Double.toString(this.value);
        }
    }

    @Override
    public Boolean booleanValue() throws ValueUnavailableException {
        throw new ValueUnavailableException("boolean", this);
    }

    @Override
    public Value add(Value value) throws TypeUnmatchedException {
        if (!this.isSameType(value)) {
            throw new TypeUnmatchedException(this.getType(), value.getType());
        }
        return new NumberValue(this.value + ((NumberValue) value).value);
    }

    @Override
    public Value sub(Value value) throws TypeUnmatchedException {
        if (!this.isSameType(value)) {
            throw new TypeUnmatchedException(this.getType(), value.getType());
        }
        return new NumberValue(this.value - ((NumberValue) value).value);
    }

    @Override
    public Value mul(Value value) throws TypeUnmatchedException {
        if (!this.isSameType(value)) {
            throw new TypeUnmatchedException(this.getType(), value.getType());
        }
        return new NumberValue(this.value * ((NumberValue) value).value);
    }

    @Override
    public Value div(Value value) throws TypeUnmatchedException {
        if (!this.isSameType(value)) {
            throw new TypeUnmatchedException(this.getType(), value.getType());
        }
        return new NumberValue(this.value / ((NumberValue) value).value);
    }

    @Override
    public Value and(Value value) throws ValueUnavailableException {
        throw new ValueUnavailableException("unable to perform and over " + this + " value");
    }

    @Override
    public Value or(Value value) throws ValueUnavailableException {
        throw new ValueUnavailableException("unable to perform or over " + this + " value");
    }

    @Override
    public Value not() throws ValueUnavailableException {
        throw new ValueUnavailableException("unable to perform not over " + this + " value");
    }

    @Override
    public BooleanValue equ(Value value) {
        if (!(value instanceof NumberValue)) {
            return new BooleanValue(false);
        }
        NumberValue numberValue = (NumberValue) value;
        return BooleanValue.valueOf(equal(this.value, numberValue.value));
    }

    @Override
    public BooleanValue les(Value value) throws TypeUnmatchedException {
        if (!(value instanceof NumberValue)) {
            throw new TypeUnmatchedException(this.getType(), value.getType());
        }
        NumberValue numberValue = (NumberValue) value;
        return BooleanValue.valueOf(less(this.value, numberValue.value));
    }

    @Override
    public BooleanValue gre(Value value) throws TypeUnmatchedException {
        if (!(value instanceof NumberValue)) {
            throw new TypeUnmatchedException(this.getType(), value.getType());
        }
        NumberValue numberValue = (NumberValue) value;
        return BooleanValue.valueOf(greater(this.value, numberValue.value));
    }

    @Override
    public BooleanValue leq(Value value) throws TypeUnmatchedException {
        if (!(value instanceof NumberValue)) {
            throw new TypeUnmatchedException(this.getType(), value.getType());
        }
        NumberValue numberValue = (NumberValue) value;
        return BooleanValue.valueOf(lessOrEqual(this.value, numberValue.value));
    }

    @Override
    public BooleanValue geq(Value value) throws TypeUnmatchedException {
        if (!(value instanceof NumberValue)) {
            throw new TypeUnmatchedException(this.getType(), value.getType());
        }
        NumberValue numberValue = (NumberValue) value;
        return BooleanValue.valueOf(greaterOrEqual(this.value, numberValue.value));
    }

    @Override
    public Value valueAt(Value value) throws ValueUnavailableException, TypeUnmatchedException {
        if (value instanceof NumberValue) {
            throw new ValueUnavailableException("unable to perform [] over " + this + " value");
        }
        throw new TypeUnmatchedException(new NumberType(), value.getType());
    }

    @Override
    public void set(Value index, Value value) throws ValueUnavailableException {
        throw new ValueUnavailableException("unable to perform set[] over " + this + " value");
    }

    @Override
    public NumberValue length() throws ValueUnavailableException {
        throw new ValueUnavailableException("length", this);
    }

    @Override
    public Value copy() {
        // Immutable: sharing the instance is safe and avoids an allocation
        // on every register assignment and stack push.
        return this;
    }
}
