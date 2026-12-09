package org.lucylang.ljvm.machine;

import org.lucylang.ljvm.machine.instruction.Instruction;
import org.lucylang.ljvm.machine.instruction.InvalidInstruction;
import org.lucylang.ljvm.machine.module.Module;
import org.lucylang.ljvm.machine.module.NotExecutableException;
import org.lucylang.ljvm.machine.module.Routine;
import org.lucylang.ljvm.scope.OverdefinedException;
import org.lucylang.ljvm.scope.Scope;
import org.lucylang.ljvm.scope.UndefinedException;
import org.lucylang.ljvm.type.TypeUnmatchedException;
import org.lucylang.ljvm.value.NoneValue;
import org.lucylang.ljvm.value.Value;
import org.lucylang.ljvm.value.ValueUnavailableException;

import java.util.Arrays;


public class Machine {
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
    protected int depth;

    public Machine() {
        this.reset();
    }

    public Machine reset() {
        this.pc = 0;
        this.currentScope = null;
        this.registers = new Value[256];
        this.base = 0;
        this.top = 0;
        this.depth = 0;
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

    private Machine execute(Instruction[] instructions, int pos, Module module) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException {
        assert instructions != null;
        assert module != null;
        if (instructions == null) {
            return this;
        }
        boolean hasReturn = false;
        this.pc = pos;
        while (this.pc < instructions.length) {
            Instruction i = instructions[this.pc];
            // Operands were checked by Routine.validate() before the call.
            if (!i.executeValid(this, module)) {
                this.pc++;
            } else {
                hasReturn = true;
                break;
            }
        }
        if (!hasReturn) {
            this.pushValue(NoneValue.NONE);
        }
        return this;
    }

    public Machine call(Module module, String routineName) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException {
        assert module != null;
        assert routineName != null;
        return this.call(module, routineName, module.getRoutine(routineName));
    }

    public Machine call(Module module, String routineName, Routine routine) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException {
        assert module != null;
        assert routine != null;
        routine.validate();
        Scope<String, Register> currentScope = this.currentScope;
        int savedBase = this.base;
        int savedTop = this.top;
        int next = this.pc;
        // The new call's registers start at the current top. Its slots are
        // null (cleared when the previous user returned), so nothing is
        // allocated per call. A name scope is only created if something
        // looks a register up by name.
        this.currentScope = null;
        this.base = this.top;
        this.top = this.base + routine.getFrameSize();
        if (this.top > this.registers.length) {
            this.registers = Arrays.copyOf(this.registers, Math.max(this.top, this.registers.length * 2));
        }
        this.depth++;
        try {
            this.execute(routine.getInstructions(), 0, module);
        } finally {
            Arrays.fill(this.registers, this.base, this.top, null);
            this.depth--;
            this.base = savedBase;
            this.top = savedTop;
            this.pc = next;
            this.currentScope = currentScope;
        }
        return this;
    }

    public Value execute(Module module) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException, NotExecutableException {
        assert module != null;
        if(!module.isMain()) {
            throw new NotExecutableException(module);
        }
        this.call(module, "main");
        return this.popValue();
    }
}
