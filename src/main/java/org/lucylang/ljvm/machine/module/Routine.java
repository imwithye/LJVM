package org.lucylang.ljvm.machine.module;

import org.lucylang.ljvm.machine.CompiledRoutine;
import org.lucylang.ljvm.machine.instruction.CallInstruction;
import org.lucylang.ljvm.machine.instruction.Instruction;
import org.lucylang.ljvm.machine.instruction.InvalidInstruction;
import org.lucylang.ljvm.machine.instruction.Operand;
import org.lucylang.ljvm.machine.instruction.RefOperand;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;

public class Routine implements Serializable {
    private static final long serialVersionUID = 1L;

    protected ArrayList<Instruction> instructions;
    // Set once every instruction has passed validate(); reset when the
    // instruction list changes. Not serialized: loaded code is revalidated.
    private transient boolean validated;
    // Array form of the instructions, built on validation for the machine.
    private transient Instruction[] compiled;
    // Number of distinct registers, i.e. the frame size of one call.
    private transient int frameSize;
    // The form the machine executes, built on validation.
    private transient CompiledRoutine compiledRoutine;

    public Routine(ArrayList<Instruction> instructions) {
        if (instructions == null) {
            this.instructions = new ArrayList<Instruction>();
        } else {
            this.instructions = instructions;
        }
    }

    public Routine(Instruction[] instructions) {
        if (instructions == null) {
            this.instructions = new ArrayList<Instruction>();
        } else {
            this.instructions = new ArrayList<Instruction>(Arrays.asList(instructions));
        }
    }

    public Routine() {
        this.instructions = new ArrayList<Instruction>();
    }

    public Routine addInstruction(Instruction instruction) {
        this.instructions.add(instruction);
        this.validated = false;
        return this;
    }

    /**
     * Validates every instruction once, so the machine can execute them
     * without checking operands on each step.
     */
    public Routine validate() throws InvalidInstruction {
        if (!this.validated) {
            for (Instruction instruction : this.instructions) {
                instruction.validate();
            }
            this.compiled = this.instructions.toArray(new Instruction[0]);
            this.frameSize = this.assignSlots();
            this.compiledRoutine = CompiledRoutine.compile(this.compiled);
            this.validated = true;
        }
        return this;
    }

    public Routine adjustCalls(Module module) throws InvalidInstruction {
        String moduleName = module.getName();
        for (int i = 0; i < instructions.size(); i++) {
            Instruction ins = instructions.get(i);
            if (ins instanceof CallInstruction) {
                CallInstruction call = (CallInstruction) ins;
                if(!call.getRef(0).contains("::") && !call.getRef(0).equals("main")) {
                    instructions.remove(i);
                    instructions.add(i, new CallInstruction(new RefOperand(moduleName + "::" + call.getRef(0))));
                    this.validated = false;
                }
            }
        }
        return this;
    }

    /**
     * Gives every register name used by this routine an index into the call
     * frame, so the machine can use an array instead of a name lookup.
     *
     * @return the number of registers
     */
    private int assignSlots() {
        HashMap<String, Integer> slots = new HashMap<String, Integer>();
        for (Instruction instruction : this.instructions) {
            if (instruction instanceof CallInstruction) {
                continue;   // its operand names a routine, not a register
            }
            for (int i = 0; i < instruction.size(); i++) {
                Operand operand = instruction.getOperand(i);
                if (operand instanceof RefOperand) {
                    RefOperand ref = (RefOperand) operand;
                    Integer slot = slots.get(ref.getValue());
                    if (slot == null) {
                        slot = slots.size();
                        slots.put(ref.getValue(), slot);
                    }
                    ref.bindSlot(this, slot);
                }
            }
        }
        return slots.size();
    }

    /**
     * @return the number of register slots a call needs; valid after validate()
     */
    public int getFrameSize() {
        return this.frameSize;
    }

    /**
     * @return the compiled form the machine runs; valid after validate()
     */
    public CompiledRoutine getCompiled() {
        return this.compiledRoutine;
    }

    public Instruction[] getInstructions() {
        if (this.validated) {
            return this.compiled;
        }
        return this.instructions.toArray(new Instruction[0]);
    }

    public ArrayList<Instruction> getInstructionsList() {
        // The caller may modify the list, so it must be validated again.
        this.validated = false;
        return this.instructions;
    }
}
