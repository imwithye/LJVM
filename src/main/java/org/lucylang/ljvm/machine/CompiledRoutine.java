package org.lucylang.ljvm.machine;

import org.lucylang.ljvm.machine.instruction.Instruction;
import org.lucylang.ljvm.machine.instruction.Operand;
import org.lucylang.ljvm.machine.instruction.RefOperand;
import org.lucylang.ljvm.machine.instruction.ValueOperand;
import org.lucylang.ljvm.value.BooleanValue;
import org.lucylang.ljvm.value.NumberValue;
import org.lucylang.ljvm.value.Value;

import org.lucylang.ljvm.machine.instruction.Type;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;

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
    // Each constant's tag and, for numbers, its value (see Tag).
    final byte[] constantTags;
    final double[] constantNumbers;
    final Instruction[] instructions;
    final int length;

    private CompiledRoutine(int[] code, Value[] constants, Instruction[] instructions) {
        this.code = code;
        this.constants = constants;
        this.constantTags = new byte[constants.length];
        this.constantNumbers = new double[constants.length];
        for (int i = 0; i < constants.length; i++) {
            Value c = constants[i];
            if (c instanceof NumberValue) {
                this.constantTags[i] = Tag.NUM;
                this.constantNumbers[i] = ((NumberValue) c).doubleValue();
            } else if (c instanceof BooleanValue) {
                this.constantTags[i] = ((BooleanValue) c).isTrue() ? Tag.TRUE : Tag.FALSE;
            } else {
                this.constantTags[i] = Tag.REF;
            }
        }
        this.instructions = instructions;
        this.length = code.length / STRIDE;
    }

    /** Run the load-time passes of {@link Optimizer}; -Dlucy.opt=false turns them off. */
    // Not final so tests can compare optimized and unoptimized runs.
    static boolean optimize = !"false".equals(System.getProperty("lucy.opt"));

    /**
     * Compiles validated instructions whose register operands are bound to
     * slots (see Routine.validate()).
     */
    public static CompiledRoutine compile(Instruction[] instructions) {
        return compile(instructions, optimize);
    }

    static CompiledRoutine compile(Instruction[] instructions, boolean optimize) {
        ArrayList<Value> constants = new ArrayList<Value>();
        ArrayList<Optimizer.Node> nodes = new ArrayList<Optimizer.Node>();
        int[] targets = new int[instructions.length];
        // Jumps whose target is a register, or outside the routine, are left
        // alone: the optimizer cannot follow them.
        boolean followable = true;
        for (int i = 0; i < instructions.length; i++) {
            int[] encoded = encode(instructions[i], constants);
            if (encoded == null) {
                encoded = new int[]{Op.GENERIC};
                Type type = instructions[i].getType();
                if (type == Type.GOTO || type == Type.BEQ || type == Type.BNE) {
                    followable = false;
                }
            }
            int[] full = Arrays.copyOf(encoded, STRIDE);
            targets[i] = NONE;
            if (full[0] == Op.GOTO) {
                targets[i] = full[1] + 1;
                full[1] = 0;
            } else if (full[0] == Op.BEQ || full[0] == Op.BNE) {
                targets[i] = full[2] + 1;
                full[2] = 0;
            }
            if (targets[i] != NONE && (targets[i] < 0 || targets[i] > instructions.length)) {
                followable = false;
            }
            nodes.add(new Optimizer.Node(full[0], full[1], full[2], full[3], instructions[i]));
        }
        Optimizer.Node end = new Optimizer.Node(Optimizer.END, 0, 0, 0, null);
        nodes.add(end);

        if (!followable) {
            // Emit exactly what was encoded, targets as given.
            int[] code = new int[instructions.length * STRIDE];
            for (int i = 0; i < instructions.length; i++) {
                Optimizer.Node n = nodes.get(i);
                code[i * STRIDE] = n.op;
                code[i * STRIDE + 1] = n.op == Op.GOTO ? targets[i] - 1 : n.a;
                code[i * STRIDE + 2] = n.op == Op.BEQ || n.op == Op.BNE ? targets[i] - 1 : n.b;
                code[i * STRIDE + 3] = n.c;
            }
            return new CompiledRoutine(code, constants.toArray(new Value[0]), instructions);
        }

        for (int i = 0; i < instructions.length; i++) {
            if (targets[i] != NONE) {
                nodes.get(i).target = nodes.get(targets[i]);
            }
        }
        if (optimize) {
            Optimizer.optimize(nodes);
        }
        return emit(nodes, constants);
    }

    private static CompiledRoutine emit(ArrayList<Optimizer.Node> nodes, ArrayList<Value> constants) {
        IdentityHashMap<Optimizer.Node, Integer> index = Optimizer.indices(nodes);
        int length = nodes.size() - 1;   // without END
        int[] code = new int[length * STRIDE];
        Instruction[] instructions = new Instruction[length];
        for (int i = 0; i < length; i++) {
            Optimizer.Node n = nodes.get(i);
            int at = i * STRIDE;
            code[at] = n.op;
            code[at + 1] = n.a;
            code[at + 2] = n.b;
            code[at + 3] = n.c;
            if (n.target != null) {
                int target = index.get(n.target) - 1;
                // The jump target is the last operand of a jump.
                if (n.op == Op.GOTO) {
                    code[at + 1] = target;
                } else if (n.op == Op.BEQ || n.op == Op.BNE) {
                    code[at + 2] = target;
                } else {
                    code[at + 3] = target;
                }
            }
            instructions[i] = n.instruction;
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
                return new int[]{ins.getType() == Type.POP ? Op.POP : Op.PEEK, dst};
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
                int op = ins.getType() == Type.BEQ ? Op.BEQ : Op.BNE;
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

    /**
     * One line per instruction: opcode and operands, slots as $n, constants
     * as their value, jump targets as instruction indices.
     */
    String disassemble() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < this.length; i++) {
            int at = i * STRIDE;
            int op = this.code[at];
            sb.append(i).append(": ").append(Op.name(op));
            if (op == Op.GENERIC) {
                sb.append(' ').append(this.instructions[i]);
            } else {
                for (int j = 1; j <= operandCount(op); j++) {
                    int v = this.code[at + j];
                    sb.append(' ');
                    if (j == operandCount(op) && isJump(op)) {
                        sb.append('@').append(v + 1);
                    } else if (v >= 0) {
                        sb.append('$').append(v);
                    } else {
                        sb.append(constant(this.constants[~v]));
                    }
                }
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String constant(Value value) {
        try {
            return value.stringValue();
        } catch (Exception e) {
            return String.valueOf(value);
        }
    }

    private static boolean isJump(int op) {
        return op == Op.GOTO || op == Op.BEQ || op == Op.BNE;
    }

    private static int operandCount(int op) {
        switch (op) {
            case Op.RET:
                return 0;
            case Op.PUSH:
            case Op.POP:
            case Op.PEEK:
            case Op.GOTO:
                return 1;
            case Op.MOV:
            case Op.NOT:
            case Op.BEQ:
            case Op.BNE:
                return 2;
            default:
                return 3;
        }
    }
}
