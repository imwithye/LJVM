package org.lucylang.ljvm.machine;

import org.lucylang.ljvm.machine.instruction.Instruction;
import org.lucylang.ljvm.machine.instruction.Operand;
import org.lucylang.ljvm.machine.instruction.RefOperand;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;

/**
 * Load-time passes over a routine's compiled instructions (see
 * {@link CompiledRoutine}). They remove the register-to-register moves the
 * code generator emits around every expression.
 *
 * All passes are local to a basic block and only touch registers that are
 * written once and read once in the whole routine, which is what the
 * generator's temporaries are. Instructions that run generically are
 * opaque: every register they name counts as read and written, and they end
 * the block.
 */
final class Optimizer {
    /**
     * One instruction. Jumps point at their target node, so instructions can
     * be removed without renumbering; the list ends with an END node that
     * stands for "past the last instruction".
     */
    static final class Node {
        int op;
        int a;
        int b;
        int c;
        Node target;
        final Instruction instruction;

        Node(int op, int a, int b, int c, Instruction instruction) {
            this.op = op;
            this.a = a;
            this.b = b;
            this.c = c;
            this.instruction = instruction;
        }
    }

    static final int END = -1;

    private final ArrayList<Node> nodes;
    private int[] defs;
    private int[] uses;
    private HashSet<Node> leaders;

    private Optimizer(ArrayList<Node> nodes) {
        this.nodes = nodes;
    }

    /**
     * Optimizes nodes in place. The list must end with an END node and every
     * jump's target must be in the list.
     */
    static void optimize(ArrayList<Node> nodes) {
        Optimizer o = new Optimizer(nodes);
        o.count();
        o.propagateCopies();
        o.forwardDestinations();
    }

    // ---- def/use ----------------------------------------------------------

    /** The register an instruction writes, or -1. SET counts: it changes its array. */
    private static int written(Node n) {
        switch (n.op) {
            case Op.MOV:
            case Op.NOT:
            case Op.ADD:
            case Op.SUB:
            case Op.MUL:
            case Op.DIV:
            case Op.AND:
            case Op.OR:
            case Op.EQU:
            case Op.LES:
            case Op.GRE:
            case Op.LEQ:
            case Op.GEQ:
            case Op.VALUEAT:
            case Op.SET:
            case Op.POP:
            case Op.PEEK:
                return n.a;
            default:
                return -1;
        }
    }

    /** True if the instruction writes a fresh value to a, without reading a's old value first as an array to modify. */
    private static boolean producesValue(Node n) {
        return written(n) >= 0 && n.op != Op.SET;
    }

    /** Which of a, b, c the instruction reads, as bits 1, 2, 4. */
    private static int readMask(Node n) {
        switch (n.op) {
            case Op.MOV:
            case Op.NOT:
                return 2;
            case Op.ADD:
            case Op.SUB:
            case Op.MUL:
            case Op.DIV:
            case Op.AND:
            case Op.OR:
            case Op.EQU:
            case Op.LES:
            case Op.GRE:
            case Op.LEQ:
            case Op.GEQ:
            case Op.VALUEAT:
                return 2 | 4;
            case Op.SET:
                return 1 | 2 | 4;
            case Op.PUSH:
            case Op.BEQ:
            case Op.BNE:
                return 1;
            default:
                return 0;
        }
    }

    private static int operand(Node n, int bit) {
        return bit == 1 ? n.a : bit == 2 ? n.b : n.c;
    }

    private static void setOperand(Node n, int bit, int value) {
        if (bit == 1) {
            n.a = value;
        } else if (bit == 2) {
            n.b = value;
        } else {
            n.c = value;
        }
    }

    /** Register slots named by a generically run instruction. */
    private static ArrayList<Integer> genericSlots(Node n) {
        ArrayList<Integer> slots = new ArrayList<Integer>();
        Instruction ins = n.instruction;
        for (int i = 0; i < ins.size(); i++) {
            Operand operand = ins.getOperand(i);
            if (operand instanceof RefOperand && ((RefOperand) operand).getSlot() >= 0) {
                slots.add(((RefOperand) operand).getSlot());
            }
        }
        return slots;
    }

    private void count() {
        int size = 0;
        for (Node n : this.nodes) {
            size = Math.max(size, Math.max(n.a, Math.max(n.b, n.c)) + 1);
            if (n.op == Op.GENERIC) {
                for (int slot : genericSlots(n)) {
                    size = Math.max(size, slot + 1);
                }
            }
        }
        this.defs = new int[size];
        this.uses = new int[size];
        for (Node n : this.nodes) {
            if (n.op == Op.GENERIC) {
                for (int slot : genericSlots(n)) {
                    this.defs[slot]++;
                    this.uses[slot]++;
                }
                continue;
            }
            int w = written(n);
            if (w >= 0) {
                this.defs[w]++;
            }
            int mask = readMask(n);
            for (int bit = 1; bit <= 4; bit <<= 1) {
                if ((mask & bit) != 0 && operand(n, bit) >= 0) {
                    this.uses[operand(n, bit)]++;
                }
            }
        }
        this.findLeaders();
    }

    /** Written once and read once in the whole routine. */
    private boolean isTemporary(int slot) {
        return slot >= 0 && this.defs[slot] == 1 && this.uses[slot] == 1;
    }

    // ---- basic blocks -----------------------------------------------------

    private static boolean endsBlock(Node n) {
        return n.target != null || n.op == Op.RET || n.op == Op.GENERIC;
    }

    private void findLeaders() {
        this.leaders = new HashSet<Node>();
        for (int i = 0; i < this.nodes.size(); i++) {
            Node n = this.nodes.get(i);
            if (i == 0) {
                this.leaders.add(n);
            }
            if (n.target != null) {
                this.leaders.add(n.target);
            }
            if (endsBlock(n) && i + 1 < this.nodes.size()) {
                this.leaders.add(this.nodes.get(i + 1));
            }
        }
    }

    /** Removes the node at index i; jumps to it go to the next node instead. */
    private void remove(int i) {
        Node gone = this.nodes.remove(i);
        Node next = this.nodes.get(i);
        for (Node n : this.nodes) {
            if (n.target == gone) {
                n.target = next;
            }
        }
        if (this.leaders.remove(gone)) {
            this.leaders.add(next);
        }
    }

    // ---- passes -----------------------------------------------------------

    /**
     * MOV t x, where t is a temporary read later in the same block by an
     * instruction that does not keep or modify it: the reader uses x
     * directly, provided x is not written in between.
     *
     * Values have copy semantics for arrays; dropping the copy is safe
     * because the readers allowed here only read their operands, and SET
     * (which stores its value operand without copying) is never one of them.
     */
    private void propagateCopies() {
        int i = 0;
        while (i < this.nodes.size()) {
            Node mov = this.nodes.get(i);
            if (mov.op == Op.MOV && isTemporary(mov.a) && mov.a != mov.b && this.propagate(i, mov)) {
                this.defs[mov.a] = 0;
                this.uses[mov.a] = 0;
                this.remove(i);
            } else {
                i++;
            }
        }
    }

    private boolean propagate(int i, Node mov) {
        int t = mov.a;
        int x = mov.b;
        for (int j = i + 1; j < this.nodes.size(); j++) {
            Node n = this.nodes.get(j);
            if (n.op == END || n.op == Op.GENERIC || this.leaders.contains(n)) {
                return false;
            }
            int mask = readMask(n);
            for (int bit = 1; bit <= 4; bit <<= 1) {
                if ((mask & bit) != 0 && operand(n, bit) == t) {
                    if (n.op == Op.SET) {
                        return false;
                    }
                    setOperand(n, bit, x);
                    return true;
                }
            }
            if (x >= 0 && written(n) == x) {
                return false;
            }
        }
        return false;
    }

    /**
     * OP t ...; MOV v t, where t is a temporary: OP writes v directly. The
     * MOV's copy is not needed because OP's result is a fresh value.
     */
    private void forwardDestinations() {
        int i = 0;
        while (i + 1 < this.nodes.size()) {
            Node producer = this.nodes.get(i);
            Node mov = this.nodes.get(i + 1);
            if (producesValue(producer) && mov.op == Op.MOV && mov.b == producer.a
                    && mov.a != mov.b && isTemporary(producer.a) && !this.leaders.contains(mov)) {
                int t = producer.a;
                producer.a = mov.a;
                this.defs[t] = 0;
                this.uses[t] = 0;
                this.remove(i + 1);
            } else {
                i++;
            }
        }
    }

    /** Index of every node in the list, for encoding jump targets. */
    static IdentityHashMap<Node, Integer> indices(ArrayList<Node> nodes) {
        IdentityHashMap<Node, Integer> index = new IdentityHashMap<Node, Integer>();
        for (int i = 0; i < nodes.size(); i++) {
            index.put(nodes.get(i), i);
        }
        return index;
    }
}
