package org.lucylang.ljvm.machine;

import org.lucylang.ljvm.machine.instruction.Instruction;
import org.lucylang.ljvm.machine.instruction.Operand;
import org.lucylang.ljvm.machine.instruction.RefOperand;
import org.lucylang.ljvm.machine.instruction.ValueOperand;
import org.lucylang.ljvm.value.NumberValue;
import org.lucylang.ljvm.value.Value;

import java.util.ArrayList;

/**
 * A routine translated for the machine's interpreter loop.
 *
 * Every instruction takes {@link #STRIDE} ints in {@link #code}: an opcode
 * from {@link Op} and up to three operands, so instruction i starts at
 * {@code i * STRIDE} and jump targets keep their instruction indices.
 * An operand {@code >= 0} is a register slot; a negative operand {@code a}
 * is the constant {@code constants[~a]}. Jump targets are stored as the
 * instruction index minus one, ready for the loop's increment.
 *
 * Instructions that are rare or not in the expected shape compile to
 * {@link Op#GENERIC} and run through their {@link Instruction} object.
 */
public final class CompiledRoutine {
    static final int STRIDE = 4;
    private static final int NONE = Integer.MIN_VALUE;

    final int[] code;
    final Value[] constants;
    final Instruction[] instructions;
    final int length;

    private CompiledRoutine(int[] code, Value[] constants, Instruction[] instructions) {
        this.code = code;
        this.constants = constants;
        this.instructions = instructions;
        this.length = instructions.length;
    }

    /**
     * Compiles validated instructions whose register operands are bound to
     * slots (see Routine.validate()).
     */
    public static CompiledRoutine compile(Instruction[] instructions) {
        int[] code = new int[instructions.length * STRIDE];
        ArrayList<Value> constants = new ArrayList<Value>();
        for (int i = 0; i < instructions.length; i++) {
            int[] encoded = encode(instructions[i], constants);
            if (encoded == null) {
                encoded = new int[]{Op.GENERIC};
            }
            System.arraycopy(encoded, 0, code, i * STRIDE, encoded.length);
        }
        return new CompiledRoutine(code, constants.toArray(new Value[0]), instructions);
    }

    /**
     * @return the opcode and operands, or null to run the instruction generically
     */
    private static int[] encode(Instruction ins, ArrayList<Value> constants) {
        switch (ins.getType()) {
            case MOV:
                return unary(Op.MOV, ins, constants);
            case NOT:
                return unary(Op.NOT, ins, constants);
            case ADD:
                return binary(Op.ADD, ins, constants);
            case SUB:
                return binary(Op.SUB, ins, constants);
            case MUL:
                return binary(Op.MUL, ins, constants);
            case DIV:
                return binary(Op.DIV, ins, constants);
            case AND:
                return binary(Op.AND, ins, constants);
            case OR:
                return binary(Op.OR, ins, constants);
            case EQU:
                return binary(Op.EQU, ins, constants);
            case LES:
                return binary(Op.LES, ins, constants);
            case GRE:
                return binary(Op.GRE, ins, constants);
            case LEQ:
                return binary(Op.LEQ, ins, constants);
            case GEQ:
                return binary(Op.GEQ, ins, constants);
            case VALUEAT:
                return binary(Op.VALUEAT, ins, constants);
            case SET: {
                // SET array index value: operand 0 is read (the array is
                // modified in place), not written.
                if (ins.size() != 3) return null;
                int array = slot(ins.getOperand(0));
                int index = operand(ins.getOperand(1), constants);
                int value = operand(ins.getOperand(2), constants);
                if (array == NONE || index == NONE || value == NONE) return null;
                return new int[]{Op.SET, array, index, value};
            }
            case PUSH: {
                if (ins.size() != 1) return null;
                int value = operand(ins.getOperand(0), constants);
                if (value == NONE) return null;
                return new int[]{Op.PUSH, value};
            }
            case POP:
            case PEEK: {
                if (ins.size() != 1) return null;
                int dst = slot(ins.getOperand(0));
                if (dst == NONE) return null;
                return new int[]{ins.getType() == org.lucylang.ljvm.machine.instruction.Type.POP ? Op.POP : Op.PEEK, dst};
            }
            case RET:
                return new int[]{Op.RET};
            case GOTO: {
                if (ins.size() != 1) return null;
                int target = target(ins.getOperand(0));
                if (target == NONE) return null;
                return new int[]{Op.GOTO, target};
            }
            case BEQ:
            case BNE: {
                if (ins.size() != 2) return null;
                int condition = operand(ins.getOperand(0), constants);
                int target = target(ins.getOperand(1));
                if (condition == NONE || target == NONE) return null;
                int op = ins.getType() == org.lucylang.ljvm.machine.instruction.Type.BEQ ? Op.BEQ : Op.BNE;
                return new int[]{op, condition, target};
            }
            default:
                return null;
        }
    }

    private static int[] unary(int op, Instruction ins, ArrayList<Value> constants) {
        if (ins.size() != 2) return null;
        int dst = slot(ins.getOperand(0));
        int a = operand(ins.getOperand(1), constants);
        if (dst == NONE || a == NONE) return null;
        return new int[]{op, dst, a};
    }

    private static int[] binary(int op, Instruction ins, ArrayList<Value> constants) {
        if (ins.size() != 3) return null;
        int dst = slot(ins.getOperand(0));
        int a = operand(ins.getOperand(1), constants);
        int b = operand(ins.getOperand(2), constants);
        if (dst == NONE || a == NONE || b == NONE) return null;
        return new int[]{op, dst, a, b};
    }

    /** A register operand's slot, or NONE. */
    private static int slot(Operand operand) {
        if (operand instanceof RefOperand && ((RefOperand) operand).getSlot() >= 0) {
            return ((RefOperand) operand).getSlot();
        }
        return NONE;
    }

    /** A register slot, a constant as ~index, or NONE. */
    private static int operand(Operand operand, ArrayList<Value> constants) {
        int slot = slot(operand);
        if (slot != NONE) {
            return slot;
        }
        if (operand instanceof ValueOperand && operand.getValue() != null) {
            constants.add((Value) operand.getValue());
            return ~(constants.size() - 1);
        }
        return NONE;
    }

    /** A constant jump target as instruction index - 1, or NONE. */
    private static int target(Operand operand) {
        if (operand instanceof ValueOperand && operand.getValue() instanceof NumberValue) {
            return ((NumberValue) operand.getValue()).intValue() - 1;
        }
        return NONE;
    }
}
