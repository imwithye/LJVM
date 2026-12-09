package org.lucylang.ljvm.machine;

import junit.framework.TestCase;
import org.lucylang.ljvm.generator.ModuleCodeGenerator;
import org.lucylang.ljvm.machine.instruction.AddInstruction;
import org.lucylang.ljvm.machine.instruction.GotoInstruction;
import org.lucylang.ljvm.machine.instruction.Instruction;
import org.lucylang.ljvm.machine.instruction.MovInstruction;
import org.lucylang.ljvm.machine.instruction.Operand;
import org.lucylang.ljvm.machine.instruction.PushInstruction;
import org.lucylang.ljvm.machine.instruction.RefOperand;
import org.lucylang.ljvm.machine.instruction.RetInstruction;
import org.lucylang.ljvm.machine.instruction.ValueOperand;
import org.lucylang.ljvm.machine.module.Module;
import org.lucylang.ljvm.machine.module.Routine;
import org.lucylang.ljvm.parser.Lexer;
import org.lucylang.ljvm.parser.Parser;
import org.lucylang.ljvm.value.NumberValue;
import org.lucylang.ljvm.value.Value;

import java.io.StringReader;

/**
 * The load-time passes keep every program's behaviour and shrink the code.
 * Each program runs with and without them.
 */
public class OptimizerTest extends TestCase {
    private static Module compile(String src) throws Exception {
        Parser parser = new Parser();
        org.lucylang.ljvm.node.Module ast = parser.parseModule(new Lexer(new StringReader(src)));
        return new ModuleCodeGenerator().visitModule(ast);
    }

    private static Value run(Module module, boolean optimize) throws Exception {
        boolean saved = CompiledRoutine.optimize;
        CompiledRoutine.optimize = optimize;
        try {
            return new Machine().execute(module);
        } finally {
            CompiledRoutine.optimize = saved;
        }
    }

    /** Runs a program both ways; both must return expected. */
    private static void assertBothWays(Value expected, String src) throws Exception {
        assertEquals("unoptimized", expected, run(compile(src), false));
        assertEquals("optimized", expected, run(compile(src), true));
    }

    private static Value runRaw(Instruction[] instructions, boolean optimize) throws Exception {
        Module module = new Module("main");
        module.defineRoutine("main", new Routine(instructions));
        return run(module, optimize);
    }

    private static CompiledRoutine compiled(Instruction[] instructions, boolean optimize) throws Exception {
        Routine routine = new Routine(instructions);
        routine.validate();
        return CompiledRoutine.compile(routine.getInstructions(), optimize);
    }

    private static CompiledRoutine compiled(String src, String routine, boolean optimize) throws Exception {
        Routine r = compile(src).getRoutine(routine);
        r.validate();
        return CompiledRoutine.compile(r.getInstructions(), optimize);
    }

    private static RefOperand r(String name) {
        return new RefOperand(name);
    }

    @SuppressWarnings("unchecked")
    private static Operand<Value> asValueOperand(Operand operand) {
        return (Operand<Value>) operand;
    }

    private static ValueOperand n(double value) {
        return new ValueOperand(new NumberValue(value));
    }

    private static final String LOOP =
            "package \"main\"\n" +
            "func main() {\n" +
            "    n = 1000\n" +
            "    sum = 0\n" +
            "    i = 0\n" +
            "    while i < n {\n" +
            "        sum = sum + i * 3 - i * 2 - i + 1\n" +
            "        i = i + 1\n" +
            "    }\n" +
            "    return sum\n" +
            "}\n";

    public void testLoopKeepsResultAndDropsMoves() throws Exception {
        assertBothWays(new NumberValue(1000), LOOP);
        CompiledRoutine before = compiled(LOOP, "main", false);
        CompiledRoutine after = compiled(LOOP, "main", true);
        String code = after.disassemble();
        assertTrue(before.length + " -> " + after.length + "\n" + code, after.length < before.length);
        // Only the three initial assignments still move; inside the loop
        // every operand is read in place and results go straight to i and sum.
        assertEquals(code, 3, code.split("MOV ", -1).length - 1);
        assertEquals(code, 15, after.length);
    }

    public void testRecursionKeepsResult() throws Exception {
        assertBothWays(new NumberValue(6765),
                "package \"main\"\n" +
                "func fib(n) {\n" +
                "    if n < 2 {\n        return n\n    } else {\n" +
                "        return fib(n - 1) + fib(n - 2)\n    }\n" +
                "}\n" +
                "func main() {\n    return fib(20)\n}\n");
    }

    public void testArrayAssignmentStillCopies() throws Exception {
        assertBothWays(new NumberValue(91),
                "package \"main\"\n" +
                "func main() {\n" +
                "    a = [1, 2]\n" +
                "    b = a\n" +
                "    b[0] = 9\n" +
                "    return a[0] + b[0] * 10\n" +
                "}\n");
    }

    public void testArrayArgumentStillCopies() throws Exception {
        assertBothWays(new NumberValue(1),
                "package \"main\"\n" +
                "func modify(array) {\n    array[0] = 2\n    return array\n}\n" +
                "func main() {\n" +
                "    array = [1, 5]\n" +
                "    modify(array)\n" +
                "    return array[0]\n" +
                "}\n");
    }

    public void testArrayStoredInArrayStillCopies() throws Exception {
        assertBothWays(new NumberValue(1),
                "package \"main\"\n" +
                "func main() {\n" +
                "    a = [0]\n" +
                "    b = [1]\n" +
                "    a[0] = b\n" +
                "    b[0] = 5\n" +
                "    c = a[0]\n" +
                "    return c[0]\n" +
                "}\n");
    }

    public void testSourceWrittenBetweenMoveAndUse() throws Exception {
        // t = x; x = 5; out = t + 1  -- t must keep x's old value.
        Instruction[] code = {
                new MovInstruction(r("x"), n(1)),
                new MovInstruction(r("t"), r("x")),
                new MovInstruction(r("x"), n(5)),
                new AddInstruction(r("out"), r("t"), n(1)),
                new PushInstruction(r("out")),
                new RetInstruction()
        };
        assertEquals(new NumberValue(2), runRaw(code, false));
        assertEquals(new NumberValue(2), runRaw(code, true));
    }

    public void testJumpToRemovedMoveGoesToItsSuccessor() throws Exception {
        Instruction[] code = {
                new GotoInstruction(n(1)),
                new MovInstruction(r("t"), n(3)),
                new AddInstruction(r("out"), r("t"), n(4)),
                new PushInstruction(r("out")),
                new RetInstruction()
        };
        assertEquals(new NumberValue(7), runRaw(code, false));
        assertEquals(new NumberValue(7), runRaw(code, true));
        assertTrue(compiled(code, true).length < 5);
    }

    public void testJumpIntoTheMiddleOfAPairKeepsTheMove() throws Exception {
        // The ADD is a jump target, so its temporary must stay a register.
        Instruction[] code = {
                new MovInstruction(r("t"), n(3)),
                new GotoInstruction(n(2)),
                new AddInstruction(r("out"), r("t"), n(4)),
                new PushInstruction(r("out")),
                new RetInstruction()
        };
        assertEquals(new NumberValue(7), runRaw(code, true));
        assertTrue(compiled(code, true).disassemble(), compiled(code, true).disassemble().contains("MOV $"));
    }

    public void testRegisterJumpTargetDisablesPasses() throws Exception {
        Instruction[] code = {
                new MovInstruction(r("target"), n(3)),
                new GotoInstruction(asValueOperand(r("target"))),
                new RetInstruction(),
                new MovInstruction(r("t"), n(3)),
                new AddInstruction(r("out"), r("t"), n(4)),
                new PushInstruction(r("out")),
                new RetInstruction()
        };
        assertEquals(new NumberValue(7), runRaw(code, true));
        assertEquals(compiled(code, false).disassemble(), compiled(code, true).disassemble());
    }
}
