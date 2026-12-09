package org.lucylang.ljvm.machine.module;

import org.lucylang.ljvm.machine.instruction.CallInstruction;
import org.lucylang.ljvm.machine.instruction.Instruction;
import org.lucylang.ljvm.machine.instruction.InvalidInstruction;
import org.lucylang.ljvm.machine.instruction.RefOperand;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;

public class Routine implements Serializable {
    private static final long serialVersionUID = 1L;

    protected ArrayList<Instruction> instructions;
    // Set once every instruction has passed validate(); reset when the
    // instruction list changes. Not serialized: loaded code is revalidated.
    private transient boolean validated;
    // Array form of the instructions, built on validation for the machine.
    private transient Instruction[] compiled;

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
