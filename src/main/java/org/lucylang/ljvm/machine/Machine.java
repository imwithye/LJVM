package org.lucylang.ljvm.machine;

import org.lucylang.ljvm.machine.instruction.InvalidInstruction;
import org.lucylang.ljvm.machine.module.Module;
import org.lucylang.ljvm.machine.module.NotExecutableException;
import org.lucylang.ljvm.machine.module.Routine;
import org.lucylang.ljvm.scope.OverdefinedException;
import org.lucylang.ljvm.scope.Scope;
import org.lucylang.ljvm.scope.UndefinedException;
import org.lucylang.ljvm.type.TypeUnmatchedException;
import org.lucylang.ljvm.value.ArrayValue;
import org.lucylang.ljvm.value.BooleanValue;
import org.lucylang.ljvm.value.NoneValue;
import org.lucylang.ljvm.value.NumberValue;
import org.lucylang.ljvm.value.Value;
import org.lucylang.ljvm.value.ValueUnavailableException;

import java.util.Arrays;

/**
 * The Lucy virtual machine.
 *
 * Calls do not recurse on the Java stack: CALL saves the running call in the
 * machine's own call stack and switches to the callee, and RET switches back,
 * all inside one interpreter loop. The call depth is therefore limited by
 * memory and {@link #MAX_CALL_DEPTH}, not by the JVM thread stack.
 */
public class Machine {
    /**
     * Maximum depth of nested Lucy calls; set with -Dlucy.maxCallDepth.
     */
    public static final int MAX_CALL_DEPTH = Integer.getInteger("lucy.maxCallDepth", 1_000_000);

    protected int pc;
    protected Scope<String, Register> currentScope;
    protected Scope<String, Module> imports;
    protected ValueStack memoryStack;
    // Registers of all active calls, as three parallel arrays. The running
    // call owns slots [base, top); a RefOperand slot is an offset from base.
    // tags[s] says what slot s holds (see Tag): a number in numbers[s], a
    // boolean in the tag itself, a Value in registers[s], or nothing (None).
    // Unboxed numbers and booleans let most instructions allocate nothing.
    protected Value[] registers;
    protected byte[] tags;
    protected double[] numbers;
    protected int base;
    protected int top;
    // Number of active calls.
    protected int depth;

    // The running call.
    private CompiledRoutine code;
    private String routineName;

    // Saved state of each caller: entry d holds the state from before the
    // call at depth d + 1 started. Parallel arrays, so a call allocates
    // nothing.
    private CompiledRoutine[] savedCode;
    private String[] savedName;
    private int[] savedPc;
    private int[] savedBase;
    private int[] savedTop;
    private Scope<String, Register>[] savedScope;

    public Machine() {
        this.reset();
    }

    @SuppressWarnings("unchecked")
    public Machine reset() {
        this.pc = 0;
        this.currentScope = null;
        this.registers = new Value[256];
        this.tags = new byte[256];
        this.numbers = new double[256];
        this.base = 0;
        this.top = 0;
        this.depth = 0;
        this.code = null;
        this.routineName = null;
        this.savedCode = new CompiledRoutine[64];
        this.savedName = new String[64];
        this.savedPc = new int[64];
        this.savedBase = new int[64];
        this.savedTop = new int[64];
        this.savedScope = (Scope<String, Register>[]) new Scope[64];
        this.imports = new Scope<String, Module>();
        this.memoryStack = new ValueStack();
        return this;
    }

    public Machine setProgramCounter(int pc) {
        this.pc = pc;
        return this;
    }

    public boolean hasFrame() {
        return this.depth > 0;
    }

    /**
     * Reads the register in the given slot of the running call.
     */
    public Value load(int slot) {
        return value(this.registers, this.tags, this.numbers, this.base, null, slot);
    }

    /**
     * Writes the register in the given slot of the running call. Values are
     * copied on assignment, so arrays keep value semantics.
     */
    public void store(int slot, Value value) {
        put(this.registers, this.tags, this.numbers, this.base + slot, value.copy());
    }

    public Register getRegister(String ref) {
        assert ref != null;
        if (this.currentScope == null) {
            this.currentScope = new Scope<String, Register>();
        }
        // Registers are created on first use. Look up without throwing:
        // building an exception per new register made every call expensive.
        Register r = this.currentScope.get(ref);
        if (r == null) {
            r = new Register(new NoneValue());
            this.currentScope.set(ref, r);
        }
        return r;
    }

    public Value getValue(String ref) {
        assert ref != null;
        return this.getRegister(ref).getValue();
    }

    public Machine pushValue(Value value) {
        assert value != null;
        this.memoryStack.push(value.copy());
        return this;
    }

    public Value popValue() {
        return this.memoryStack.pop();
    }

    public Value peekValue() {
        return this.memoryStack.peek();
    }

    /**
     * Starts a call of the routine from the running one: saves the caller's
     * state and switches to the callee. Used by CALL; the interpreter loop
     * then continues in the callee. The program counter is left at -1 so the
     * loop's increment starts the callee at its first instruction.
     *
     * @throws StackOverflowException if the call depth would exceed {@link #MAX_CALL_DEPTH}
     */
    public void enter(Routine routine, String name) throws InvalidInstruction {
        if (this.depth >= MAX_CALL_DEPTH) {
            throw new StackOverflowException(MAX_CALL_DEPTH, this.callTrace(name));
        }
        routine.validate();
        int d = this.depth;
        if (d == this.savedPc.length) {
            int n = d * 2;
            this.savedCode = Arrays.copyOf(this.savedCode, n);
            this.savedName = Arrays.copyOf(this.savedName, n);
            this.savedPc = Arrays.copyOf(this.savedPc, n);
            this.savedBase = Arrays.copyOf(this.savedBase, n);
            this.savedTop = Arrays.copyOf(this.savedTop, n);
            this.savedScope = Arrays.copyOf(this.savedScope, n);
        }
        this.savedCode[d] = this.code;
        this.savedName[d] = this.routineName;
        this.savedPc[d] = this.pc;
        this.savedBase[d] = this.base;
        this.savedTop[d] = this.top;
        this.savedScope[d] = this.currentScope;
        this.depth = d + 1;

        // The callee's registers start at the current top. Its slots are null
        // (cleared when their previous user returned), so nothing is
        // allocated. A name scope is only created if something looks a
        // register up by name.
        this.base = this.top;
        this.top = this.base + routine.getFrameSize();
        if (this.top > this.registers.length) {
            int n = Math.max(this.top, this.registers.length * 2);
            this.registers = Arrays.copyOf(this.registers, n);
            this.tags = Arrays.copyOf(this.tags, n);
            this.numbers = Arrays.copyOf(this.numbers, n);
        }
        this.code = routine.getCompiled();
        this.routineName = name;
        this.currentScope = null;
        this.pc = -1;
    }

    /**
     * Ends the running call and restores its caller, with the program counter
     * back on the caller's CALL instruction.
     */
    private void leave() {
        Arrays.fill(this.tags, this.base, this.top, Tag.EMPTY);
        Arrays.fill(this.registers, this.base, this.top, null);
        int d = --this.depth;
        this.code = this.savedCode[d];
        this.routineName = this.savedName[d];
        this.pc = this.savedPc[d];
        this.base = this.savedBase[d];
        this.top = this.savedTop[d];
        this.currentScope = this.savedScope[d];
        this.savedCode[d] = null;
        this.savedName[d] = null;
        this.savedScope[d] = null;
    }

    // Operands of compiled code are a register slot (>= 0) of the frame at
    // base, or a constant (~index). r, t and d are the registers, tags and
    // numbers; k, kt and kd the constants, their tags and numbers.

    private static byte tag(byte[] t, int base, byte[] kt, int operand) {
        return operand >= 0 ? t[base + operand] : kt[~operand];
    }

    /** The number in an operand whose tag is NUM. */
    private static double num(double[] d, int base, double[] kd, int operand) {
        return operand >= 0 ? d[base + operand] : kd[~operand];
    }

    /** An operand as a Value, boxing a number or boolean. */
    private static Value value(Value[] r, byte[] t, double[] d, int base, Value[] k, int operand) {
        if (operand < 0) {
            return k[~operand];
        }
        int s = base + operand;
        switch (t[s]) {
            case Tag.NUM:
                return new NumberValue(d[s]);
            case Tag.TRUE:
                return BooleanValue.TRUE;
            case Tag.FALSE:
                return BooleanValue.FALSE;
            case Tag.REF:
                return r[s];
            default:
                return NoneValue.NONE;
        }
    }

    /** Stores a Value in absolute slot s, unboxing numbers and booleans. */
    private static void put(Value[] r, byte[] t, double[] d, int s, Value value) {
        if (value instanceof NumberValue) {
            d[s] = ((NumberValue) value).doubleValue();
            t[s] = Tag.NUM;
        } else if (value instanceof BooleanValue) {
            t[s] = ((BooleanValue) value).isTrue() ? Tag.TRUE : Tag.FALSE;
        } else {
            r[s] = value;
            t[s] = Tag.REF;
        }
    }

    /** Copies the top of the operand stack into absolute slot s. */
    private void take(Value[] r, byte[] t, double[] d, int s) {
        ValueStack stack = this.memoryStack;
        byte g = stack.topTag();
        if (g == Tag.NUM) {
            d[s] = stack.topNumber();
            t[s] = Tag.NUM;
        } else if (g == Tag.TRUE || g == Tag.FALSE) {
            t[s] = g;
        } else {
            r[s] = stack.topValue().copy();
            t[s] = Tag.REF;
        }
    }

    /** A branch condition operand. */
    private static boolean condition(Value[] r, byte[] t, double[] d, int base, Value[] k, byte[] kt, int operand) throws ValueUnavailableException {
        byte g = tag(t, base, kt, operand);
        if (g == Tag.TRUE) {
            return true;
        }
        if (g == Tag.FALSE) {
            return false;
        }
        return isTrue(value(r, t, d, base, k, operand));
    }

    /**
     * A branch condition; non-booleans throw as Value.booleanValue() does.
     */
    private static boolean isTrue(Value value) throws ValueUnavailableException {
        if (value instanceof BooleanValue) {
            return ((BooleanValue) value).isTrue();
        }
        return value.booleanValue();
    }

    /**
     * The interpreter loop: runs compiled code until the call depth drops back
     * to stopDepth.
     *
     * The running call's code, constants, registers, base and program counter
     * are kept in locals. They are written back to the fields before anything
     * that uses or changes them (calls, returns, generic instructions) and
     * reloaded after.
     *
     * Numbers and booleans in registers and constants are unboxed (see Tag).
     * Arithmetic, comparisons, branches and array indexing on them compute
     * directly without allocating; other operand types are boxed into Values
     * and go through the Value methods, which also raise the type errors.
     */
    private void run(Module module, int stopDepth) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException {
        CompiledRoutine routine = this.code;
        int[] code = routine.code;
        Value[] k = routine.constants;
        byte[] kt = routine.constantTags;
        double[] kd = routine.constantNumbers;
        Value[] r = this.registers;
        byte[] t = this.tags;
        double[] d = this.numbers;
        int base = this.base;
        int pc = this.pc;
        while (true) {
            if (pc >= routine.length) {
                // Falling off the end returns None.
                this.pushValue(NoneValue.NONE);
                this.leave();
                if (this.depth == stopDepth) {
                    return;
                }
                routine = this.code;
                code = routine.code;
                k = routine.constants;
                kt = routine.constantTags;
                kd = routine.constantNumbers;
                r = this.registers;
                t = this.tags;
                d = this.numbers;
                base = this.base;
                pc = this.pc + 1;
                continue;
            }
            int i = pc * CompiledRoutine.STRIDE;
            switch (code[i]) {
                case Op.MOV: {
                    int a = code[i + 2];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM) {
                        d[s] = num(d, base, kd, a);
                        t[s] = Tag.NUM;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).copy());
                    }
                    break;
                }
                case Op.ADD: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM && tag(t, base, kt, b) == Tag.NUM) {
                        d[s] = num(d, base, kd, a) + num(d, base, kd, b);
                        t[s] = Tag.NUM;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).add(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.SUB: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM && tag(t, base, kt, b) == Tag.NUM) {
                        d[s] = num(d, base, kd, a) - num(d, base, kd, b);
                        t[s] = Tag.NUM;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).sub(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.MUL: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM && tag(t, base, kt, b) == Tag.NUM) {
                        d[s] = num(d, base, kd, a) * num(d, base, kd, b);
                        t[s] = Tag.NUM;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).mul(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.DIV: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM && tag(t, base, kt, b) == Tag.NUM) {
                        d[s] = num(d, base, kd, a) / num(d, base, kd, b);
                        t[s] = Tag.NUM;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).div(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.AND:
                    put(r, t, d, base + code[i + 1], value(r, t, d, base, k, code[i + 2]).and(value(r, t, d, base, k, code[i + 3])).copy());
                    break;
                case Op.OR:
                    put(r, t, d, base + code[i + 1], value(r, t, d, base, k, code[i + 2]).or(value(r, t, d, base, k, code[i + 3])).copy());
                    break;
                case Op.NOT:
                    put(r, t, d, base + code[i + 1], value(r, t, d, base, k, code[i + 2]).not().copy());
                    break;
                case Op.EQU: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM && tag(t, base, kt, b) == Tag.NUM) {
                        t[s] = NumberValue.equal(num(d, base, kd, a), num(d, base, kd, b)) ? Tag.TRUE : Tag.FALSE;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).equ(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.LES: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM && tag(t, base, kt, b) == Tag.NUM) {
                        t[s] = NumberValue.less(num(d, base, kd, a), num(d, base, kd, b)) ? Tag.TRUE : Tag.FALSE;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).les(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.GRE: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM && tag(t, base, kt, b) == Tag.NUM) {
                        t[s] = NumberValue.greater(num(d, base, kd, a), num(d, base, kd, b)) ? Tag.TRUE : Tag.FALSE;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).gre(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.LEQ: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM && tag(t, base, kt, b) == Tag.NUM) {
                        t[s] = NumberValue.lessOrEqual(num(d, base, kd, a), num(d, base, kd, b)) ? Tag.TRUE : Tag.FALSE;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).leq(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.GEQ: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    if (tag(t, base, kt, a) == Tag.NUM && tag(t, base, kt, b) == Tag.NUM) {
                        t[s] = NumberValue.greaterOrEqual(num(d, base, kd, a), num(d, base, kd, b)) ? Tag.TRUE : Tag.FALSE;
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).geq(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.VALUEAT: {
                    int a = code[i + 2];
                    int b = code[i + 3];
                    int s = base + code[i + 1];
                    Value array = a >= 0 && t[base + a] == Tag.REF ? r[base + a] : null;
                    if (array instanceof ArrayValue && tag(t, base, kt, b) == Tag.NUM) {
                        // Same as valueAt() with a number index, without boxing it.
                        Value element = ((ArrayValue) array).get((int) num(d, base, kd, b));
                        put(r, t, d, s, element.copy());
                    } else {
                        put(r, t, d, s, value(r, t, d, base, k, a).valueAt(value(r, t, d, base, k, b)).copy());
                    }
                    break;
                }
                case Op.SET: {
                    // Modifies the array held in the register in place.
                    int a = code[i + 1];
                    int b = code[i + 2];
                    Value array = a >= 0 && t[base + a] == Tag.REF ? r[base + a] : null;
                    if (array instanceof ArrayValue && tag(t, base, kt, b) == Tag.NUM) {
                        ((ArrayValue) array).set((int) num(d, base, kd, b), value(r, t, d, base, k, code[i + 3]));
                    } else {
                        value(r, t, d, base, k, a).set(value(r, t, d, base, k, b), value(r, t, d, base, k, code[i + 3]));
                    }
                    break;
                }
                case Op.PUSH: {
                    int a = code[i + 1];
                    byte g = tag(t, base, kt, a);
                    if (g == Tag.NUM) {
                        this.memoryStack.pushNumber(num(d, base, kd, a));
                    } else if (g == Tag.TRUE || g == Tag.FALSE) {
                        this.memoryStack.pushTag(g);
                    } else {
                        this.memoryStack.push(value(r, t, d, base, k, a).copy());
                    }
                    break;
                }
                case Op.POP:
                    this.take(r, t, d, base + code[i + 1]);
                    this.memoryStack.drop();
                    break;
                case Op.PEEK:
                    this.take(r, t, d, base + code[i + 1]);
                    break;
                case Op.GOTO:
                    pc = code[i + 1];
                    break;
                case Op.BEQ:
                    if (condition(r, t, d, base, k, kt, code[i + 1])) {
                        pc = code[i + 2];
                    }
                    break;
                case Op.BNE:
                    if (!condition(r, t, d, base, k, kt, code[i + 1])) {
                        pc = code[i + 2];
                    }
                    break;
                case Op.RET:
                    this.leave();
                    if (this.depth == stopDepth) {
                        return;
                    }
                    routine = this.code;
                    code = routine.code;
                    k = routine.constants;
                    kt = routine.constantTags;
                    kd = routine.constantNumbers;
                    r = this.registers;
                    t = this.tags;
                    d = this.numbers;
                    base = this.base;
                    pc = this.pc;
                    break;
                default: {
                    // Op.GENERIC: run the instruction object. It may jump,
                    // enter a call (CALL) or return, so sync state around it.
                    this.pc = pc;
                    boolean returned = routine.instructions[pc].executeValid(this, module);
                    if (returned) {
                        this.leave();
                        if (this.depth == stopDepth) {
                            return;
                        }
                    }
                    routine = this.code;
                    code = routine.code;
                    k = routine.constants;
                    kt = routine.constantTags;
                    kd = routine.constantNumbers;
                    r = this.registers;
                    t = this.tags;
                    d = this.numbers;
                    base = this.base;
                    pc = this.pc;
                    break;
                }
            }
            pc++;
        }
    }

    public Machine call(Module module, String routineName) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException {
        assert module != null;
        assert routineName != null;
        return this.call(module, routineName, module.getRoutine(routineName));
    }

    /**
     * Calls a routine and runs it, and everything it calls, to completion.
     * Its return value is left on the operand stack.
     */
    public Machine call(Module module, String routineName, Routine routine) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException {
        assert module != null;
        assert routine != null;
        int stopDepth = this.depth;
        this.enter(routine, routineName);
        this.pc = 0;
        try {
            this.run(module, stopDepth);
        } catch (Throwable t) {
            // Unwind the calls this invocation started, then rethrow.
            while (this.depth > stopDepth) {
                this.leave();
            }
            throw t;
        }
        return this;
    }

    /**
     * Describes the active calls plus the one being entered, innermost first,
     * collapsing runs of the same routine.
     */
    private String callTrace(String entering) {
        // Innermost first: the routine being entered, the running one, then
        // each caller. savedName[0] is the state before the first call.
        int count = this.depth + 1;
        String[] names = new String[count];
        names[0] = entering;
        names[1] = this.routineName;
        for (int i = 2; i < count; i++) {
            names[i] = this.savedName[this.depth - i + 1];
        }
        StringBuilder trace = new StringBuilder();
        int lines = 0;
        for (int i = 0; i < count && lines < 20; ) {
            int j = i;
            while (j + 1 < count && names[j + 1] != null && names[j + 1].equals(names[i])) {
                j++;
            }
            trace.append("    at ").append(names[i]).append('\n');
            if (j > i) {
                trace.append("    ... ").append(j - i).append(" more call(s) of ").append(names[i]).append('\n');
            }
            lines++;
            i = j + 1;
        }
        return trace.toString();
    }

    public Value execute(Module module) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException, NotExecutableException {
        assert module != null;
        if (!module.isMain()) {
            throw new NotExecutableException(module);
        }
        this.call(module, "main");
        return this.popValue();
    }
}
