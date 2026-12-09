package org.lucylang.ljvm.machine.instruction;

import org.lucylang.ljvm.machine.Machine;
import org.lucylang.ljvm.machine.module.Module;
import org.lucylang.ljvm.scope.UndefinedException;

import java.util.ArrayList;

public class PeekInstruction extends Instruction {
    public PeekInstruction(Operand<String> ref) {
        this.type = Type.PEEK;
        this.operands = new ArrayList<Operand>();
        this.operands.add(ref);

        this.validSize = 1;
        this.validRefs = new int[]{0};
    }

    @Override
    public boolean executeValid(Machine vm, Module module) throws InvalidInstruction, UndefinedException {
        this.setValue(vm, 0, vm.peekValue());
        return false;
    }
}
