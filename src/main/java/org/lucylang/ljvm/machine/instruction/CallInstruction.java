package org.lucylang.ljvm.machine.instruction;

import org.lucylang.ljvm.machine.Machine;
import org.lucylang.ljvm.machine.module.Module;
import org.lucylang.ljvm.machine.module.Routine;
import org.lucylang.ljvm.scope.OverdefinedException;
import org.lucylang.ljvm.scope.UndefinedException;
import org.lucylang.ljvm.type.TypeUnmatchedException;
import org.lucylang.ljvm.value.ValueUnavailableException;

import java.util.ArrayList;

public class CallInstruction extends Instruction {
    // Resolved target, cached per module so the name is looked up only once.
    private transient Module resolvedIn;
    private transient Routine target;

    public CallInstruction(Operand target) {
        this.type = Type.CALL;
        this.operands = new ArrayList<Operand>();
        this.operands.add(target);

        this.validSize = 1;
        this.validRefs = new int[]{};
    }

    @Override
    public boolean executeValid(Machine vm, Module module) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException {
        String routineName = this.getRef(0);
        if (this.resolvedIn != module) {
            this.target = module.getRoutine(routineName);
            this.resolvedIn = module;
        }
        // Switches the machine to the callee; the interpreter loop continues
        // there and comes back here on return. No Java recursion.
        vm.enter(this.target, routineName);
        return false;
    }
}
