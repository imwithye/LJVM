package org.lucylang.ljvm.machine;

/**
 * Opcodes of compiled routines (see {@link CompiledRoutine}).
 */
final class Op {
    /** Run the original Instruction object; for rare or unusual instructions. */
    static final int GENERIC = 0;
    static final int MOV = 1;
    static final int ADD = 2;
    static final int SUB = 3;
    static final int MUL = 4;
    static final int DIV = 5;
    static final int AND = 6;
    static final int OR = 7;
    static final int NOT = 8;
    static final int EQU = 9;
    static final int LES = 10;
    static final int GRE = 11;
    static final int LEQ = 12;
    static final int GEQ = 13;
    static final int PUSH = 14;
    static final int POP = 15;
    static final int PEEK = 16;
    static final int RET = 17;
    static final int GOTO = 18;
    static final int BEQ = 19;
    static final int BNE = 20;
    static final int VALUEAT = 21;
    static final int SET = 22;

    private static final String[] NAMES = {
            "GENERIC", "MOV", "ADD", "SUB", "MUL", "DIV", "AND", "OR", "NOT", "EQU",
            "LES", "GRE", "LEQ", "GEQ", "PUSH", "POP", "PEEK", "RET", "GOTO", "BEQ",
            "BNE", "VALUEAT", "SET"
    };

    static String name(int op) {
        return op >= 0 && op < NAMES.length ? NAMES[op] : "OP" + op;
    }

    private Op() {
    }
}
