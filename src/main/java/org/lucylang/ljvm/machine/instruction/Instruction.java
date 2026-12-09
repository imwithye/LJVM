package org.lucylang.ljvm.machine.instruction;

import org.lucylang.ljvm.machine.Machine;
import org.lucylang.ljvm.machine.module.Module;
import org.lucylang.ljvm.scope.OverdefinedException;
import org.lucylang.ljvm.machine.Register;
import org.lucylang.ljvm.scope.UndefinedException;
import org.lucylang.ljvm.type.TypeUnmatchedException;
import org.lucylang.ljvm.value.StringValue;
import org.lucylang.ljvm.value.Value;
import org.lucylang.ljvm.value.ValueUnavailableException;

import java.io.Serializable;
import java.util.ArrayList;

public abstract class Instruction implements Serializable {
    protected Type type = Type.NULL;
    protected ArrayList<Operand> operands;
    protected int validSize;
    protected int[] validRefs;

    public Type getType() {
        return this.type;
    }

    public boolean isValid() {
        try {
            if (this.validate()) {
                return true;
            } else {
                return false;
            }
        } catch (InvalidInstruction e) {
            return false;
        }
    }

    public boolean validate() throws InvalidInstruction {
        return this.checkValid(this.validSize, this.validRefs);
    }

    public int size() {
        return this.operands.size();
    }

    public Operand getOperand(int pos) {
        return this.operands.get(pos);
    }

    protected boolean checkValid(int size, int[] refs) throws InvalidInstruction {
        if (this.size() != size) {
            throw new InvalidInstruction(size, this.size(), this);
        }
        for (int i = 0; i < refs.length; i++) {
            if (!(this.getOperand(i).getValue() instanceof String)) {
                throw new InvalidInstruction(this.getOperand(i).getValue(), this);
            } else {
                String ref = (String) this.getOperand(i).getValue();
                if (ref == null) {
                    throw new InvalidInstruction(this);
                }
            }
        }
        return true;
    }

    public String getRef(int pos) throws InvalidInstruction {
        Operand operand = this.getOperand(pos);
        if (operand.getValue() instanceof String) {
            return (String) operand.getValue();
        } else {
            throw new InvalidInstruction(operand.getValue(), this);
        }
    }

    public Value getValue(Machine vm, int pos) throws InvalidInstruction {
        Operand operand = this.getOperand(pos);
        if (operand instanceof RefOperand) {
            RefOperand ref = (RefOperand) operand;
            if (ref.getSlot() >= 0 && vm.hasFrame()) {
                return vm.load(ref.getSlot());
            }
            return vm.getValue(ref.getValue());
        }
        if (operand.getValue() instanceof String) {
            return vm.getValue((String) operand.getValue());
        } else if (operand.getValue() instanceof Value) {
            return (Value) operand.getValue();
        } else {
            throw new InvalidInstruction(operand.getValue(), this);
        }
    }

    /**
     * Stores a value into the register named by the operand at pos.
     */
    public void setValue(Machine vm, int pos, Value value) throws InvalidInstruction {
        Operand operand = this.getOperand(pos);
        if (operand instanceof RefOperand) {
            RefOperand ref = (RefOperand) operand;
            if (ref.getSlot() >= 0 && vm.hasFrame()) {
                vm.store(ref.getSlot(), value);
            } else {
                vm.getRegister(ref.getValue()).assignValue(value);
            }
            return;
        }
        throw new InvalidInstruction(operand.getValue(), this);
    }

    /**
     * Looks a register up by name, outside the frame of a routine call.
     */
    public Register getRegister(Machine vm, int pos) throws InvalidInstruction {
        Operand operand = this.getOperand(pos);
        if (operand.getValue() instanceof String) {
            return vm.getRegister((String) operand.getValue());
        } else {
            throw new InvalidInstruction(operand.getValue(), this);
        }
    }

    public String toString() {
        String string = new String();
        try {
            string += this.type;
            for (int i = 0; i < this.size(); i++) {
                Operand op = this.getOperand(i);
                if (op.getValue() instanceof String) {
                    string += " " + op.getValue();
                } else if (op.getValue() instanceof StringValue) {
                    String value = ((ValueOperand) op).getValue().stringValue();
                    if (value.equals("\t")) {
                        value = "\\t";
                    } else if (value.equals("\n")) {
                        value = "\\n";
                    }
                    string += " " + "\"" + value + "\"";
                } else {
                    string += " " + ((ValueOperand) op).getValue().stringValue();
                }
            }
            return string;
        } catch (Exception e) {
            e.printStackTrace();
            return string;
        }
    }

    public boolean execute(Machine vm, Module module) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException {
        this.validate();
        return this.executeValid(vm, module);
    }

    public abstract boolean executeValid(Machine vm, Module module) throws InvalidInstruction, TypeUnmatchedException, ValueUnavailableException, UndefinedException, OverdefinedException;
}
