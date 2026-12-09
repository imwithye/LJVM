package org.lucylang.ljvm.machine;

import org.lucylang.ljvm.machine.instruction.InvalidInstruction;
import org.lucylang.ljvm.machine.module.Module;
import org.lucylang.ljvm.machine.module.NotExecutableException;
import org.lucylang.ljvm.machine.module.Routine;
import org.lucylang.ljvm.scope.OverdefinedException;
import org.lucylang.ljvm.scope.Scope;
import org.lucylang.ljvm.scope.UndefinedException;
import org.lucylang.ljvm.type.TypeUnmatchedException;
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
    // Registers of all active calls in one array. The running call owns
    // registers[base, top); a RefOperand slot is an offset from base. Empty
    // slots are null and read as None.
    protected Value[] registers;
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
        Value value = this.registers[this.base + slot];
        return value == null ? NoneValue.NONE : value;
    }

    /**
     * Writes the register in the given slot of the running call. Values are
     * copied on assignment, so arrays keep value semantics.
     */
    public void store(int slot, Value value) {
        this.registers[this.base + slot] = value.copy();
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
            this.registers = Arrays.copyOf(this.registers, Math.max(this.top, this.registers.length * 2));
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

    /**
     * Reads an operand of compiled code: a register slot (>= 0) of the frame
     * at base, or a constant (~index).
     */
    private static Value read(Value[] registers, int base, Value[] constants, int operand) {
        if (operand >= 0) {
            Value value = registers[base + operand];
            return value == null ? NoneValue.NONE : value;
        }
        return constants[~operand];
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
     * Arithmetic, comparisons and branches have fast paths for numbers and
     * booleans that compute directly; other operand types go through the
     * Value methods, which also raise the type errors.
     */
    private void run(Module module, int stopDepth) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException {
        CompiledRoutine routine = this.code;
        int[] code = routine.code;
        Value[] k = routine.constants;
        Value[] r = this.registers;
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
                r = this.registers;
                base = this.base;
                pc = this.pc + 1;
                continue;
            }
            int i = pc * CompiledRoutine.STRIDE;
            switch (code[i]) {
                case Op.MOV:
                    r[base + code[i + 1]] = read(r, base, k, code[i + 2]).copy();
                    break;
                case Op.ADD: {
                    Value a = read(r, base, k, code[i + 2]);
                    Value b = read(r, base, k, code[i + 3]);
                    r[base + code[i + 1]] = a instanceof NumberValue && b instanceof NumberValue
                            ? new NumberValue(((NumberValue) a).doubleValue() + ((NumberValue) b).doubleValue())
                            : a.add(b).copy();
                    break;
                }
                case Op.SUB: {
                    Value a = read(r, base, k, code[i + 2]);
                    Value b = read(r, base, k, code[i + 3]);
                    r[base + code[i + 1]] = a instanceof NumberValue && b instanceof NumberValue
                            ? new NumberValue(((NumberValue) a).doubleValue() - ((NumberValue) b).doubleValue())
                            : a.sub(b).copy();
                    break;
                }
                case Op.MUL: {
                    Value a = read(r, base, k, code[i + 2]);
                    Value b = read(r, base, k, code[i + 3]);
                    r[base + code[i + 1]] = a instanceof NumberValue && b instanceof NumberValue
                            ? new NumberValue(((NumberValue) a).doubleValue() * ((NumberValue) b).doubleValue())
                            : a.mul(b).copy();
                    break;
                }
                case Op.DIV: {
                    Value a = read(r, base, k, code[i + 2]);
                    Value b = read(r, base, k, code[i + 3]);
                    r[base + code[i + 1]] = a instanceof NumberValue && b instanceof NumberValue
                            ? new NumberValue(((NumberValue) a).doubleValue() / ((NumberValue) b).doubleValue())
                            : a.div(b).copy();
                    break;
                }
                case Op.AND:
                    r[base + code[i + 1]] = read(r, base, k, code[i + 2]).and(read(r, base, k, code[i + 3])).copy();
                    break;
                case Op.OR:
                    r[base + code[i + 1]] = read(r, base, k, code[i + 2]).or(read(r, base, k, code[i + 3])).copy();
                    break;
                case Op.NOT:
                    r[base + code[i + 1]] = read(r, base, k, code[i + 2]).not().copy();
                    break;
                case Op.EQU: {
                    Value a = read(r, base, k, code[i + 2]);
                    Value b = read(r, base, k, code[i + 3]);
                    r[base + code[i + 1]] = a instanceof NumberValue && b instanceof NumberValue
                            ? BooleanValue.valueOf(NumberValue.equal(((NumberValue) a).doubleValue(), ((NumberValue) b).doubleValue()))
                            : a.equ(b).copy();
                    break;
                }
                case Op.LES: {
                    Value a = read(r, base, k, code[i + 2]);
                    Value b = read(r, base, k, code[i + 3]);
                    r[base + code[i + 1]] = a instanceof NumberValue && b instanceof NumberValue
                            ? BooleanValue.valueOf(NumberValue.less(((NumberValue) a).doubleValue(), ((NumberValue) b).doubleValue()))
                            : a.les(b).copy();
                    break;
                }
                case Op.GRE: {
                    Value a = read(r, base, k, code[i + 2]);
                    Value b = read(r, base, k, code[i + 3]);
                    r[base + code[i + 1]] = a instanceof NumberValue && b instanceof NumberValue
                            ? BooleanValue.valueOf(NumberValue.greater(((NumberValue) a).doubleValue(), ((NumberValue) b).doubleValue()))
                            : a.gre(b).copy();
                    break;
                }
                case Op.LEQ: {
                    Value a = read(r, base, k, code[i + 2]);
                    Value b = read(r, base, k, code[i + 3]);
                    r[base + code[i + 1]] = a instanceof NumberValue && b instanceof NumberValue
                            ? BooleanValue.valueOf(NumberValue.lessOrEqual(((NumberValue) a).doubleValue(), ((NumberValue) b).doubleValue()))
                            : a.leq(b).copy();
                    break;
                }
                case Op.GEQ: {
                    Value a = read(r, base, k, code[i + 2]);
                    Value b = read(r, base, k, code[i + 3]);
                    r[base + code[i + 1]] = a instanceof NumberValue && b instanceof NumberValue
                            ? BooleanValue.valueOf(NumberValue.greaterOrEqual(((NumberValue) a).doubleValue(), ((NumberValue) b).doubleValue()))
                            : a.geq(b).copy();
                    break;
                }
                case Op.VALUEAT:
                    r[base + code[i + 1]] = read(r, base, k, code[i + 2]).valueAt(read(r, base, k, code[i + 3])).copy();
                    break;
                case Op.SET:
                    // Modifies the array held in the register in place.
                    read(r, base, k, code[i + 1]).set(read(r, base, k, code[i + 2]), read(r, base, k, code[i + 3]));
                    break;
                case Op.PUSH:
                    this.memoryStack.push(read(r, base, k, code[i + 1]).copy());
                    break;
                case Op.POP:
                    r[base + code[i + 1]] = this.memoryStack.peek().copy();
                    this.memoryStack.pop();
                    break;
                case Op.PEEK:
                    r[base + code[i + 1]] = this.memoryStack.peek().copy();
                    break;
                case Op.GOTO:
                    pc = code[i + 1];
                    break;
                case Op.BEQ:
                    if (isTrue(read(r, base, k, code[i + 1]))) {
                        pc = code[i + 2];
                    }
                    break;
                case Op.BNE:
                    if (!isTrue(read(r, base, k, code[i + 1]))) {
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
                    r = this.registers;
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
                    r = this.registers;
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
