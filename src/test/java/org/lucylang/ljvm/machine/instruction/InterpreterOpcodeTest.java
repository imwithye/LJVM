package org.lucylang.ljvm.machine.instruction;

import junit.framework.Test;
import junit.framework.TestSuite;
import org.lucylang.ljvm.machine.Machine;
import org.lucylang.ljvm.machine.module.Module;
import org.lucylang.ljvm.machine.module.Routine;
import org.lucylang.ljvm.type.TypeUnmatchedException;
import org.lucylang.ljvm.value.ArrayValue;
import org.lucylang.ljvm.value.BooleanValue;
import org.lucylang.ljvm.value.NoneValue;
import org.lucylang.ljvm.value.NumberValue;
import org.lucylang.ljvm.value.StringValue;
import org.lucylang.ljvm.value.Value;
import org.lucylang.ljvm.value.ValueUnavailableException;

/**
 * Covers every opcode of the compiled interpreter loop, with register and
 * constant operands, plus instructions that fall back to the generic path.
 */
public class InterpreterOpcodeTest extends InstructionTest {
    public InterpreterOpcodeTest(String testName) {
        super(testName);
    }

    public static Test suite() {
        return new TestSuite(InterpreterOpcodeTest.class);
    }

    private static RefOperand r(String name) {
        return new RefOperand(name);
    }

    private static ValueOperand n(double value) {
        return new ValueOperand(new NumberValue(value));
    }

    private static ValueOperand b(boolean value) {
        return new ValueOperand(new BooleanValue(value));
    }

    /** Computes op(x, y) through registers, and through constants. */
    private void assertBinary(Value expected, String op, Value x, Value y) throws Exception {
        Instruction viaRegisters = binary(op, r("out"), r("x"), r("y"));
        assertEquals(op + " via registers", expected, execMain(new Instruction[]{
                new MovInstruction(r("x"), new ValueOperand(x)),
                new MovInstruction(r("y"), new ValueOperand(y)),
                viaRegisters,
                new PushInstruction(r("out")),
                new RetInstruction()
        }));
        Instruction viaConstants = binary(op, r("out"), new ValueOperand(x), new ValueOperand(y));
        assertEquals(op + " via constants", expected, execMain(new Instruction[]{
                viaConstants,
                new PushInstruction(r("out")),
                new RetInstruction()
        }));
    }

    private static Instruction binary(String op, RefOperand out, Operand x, Operand y) {
        switch (op) {
            case "add": return new AddInstruction(out, x, y);
            case "sub": return new SubInstruction(out, x, y);
            case "mul": return new MulInstruction(out, x, y);
            case "div": return new DivInstruction(out, x, y);
            case "and": return new AndInstruction(out, x, y);
            case "or": return new OrInstruction(out, x, y);
            case "equ": return new EquInstruction(out, x, y);
            case "les": return new LesInstruction(out, x, y);
            case "gre": return new GreInstruction(out, x, y);
            case "leq": return new LeqInstruction(out, x, y);
            case "geq": return new GeqInstruction(out, x, y);
            case "valueAt": return new ValueAtInstruction(out, x, y);
            default: throw new IllegalArgumentException(op);
        }
    }

    public void testArithmetic() throws Exception {
        assertBinary(new NumberValue(7), "add", new NumberValue(3), new NumberValue(4));
        assertBinary(new StringValue("ab"), "add", new StringValue("a"), new StringValue("b"));
        assertBinary(new NumberValue(-1), "sub", new NumberValue(3), new NumberValue(4));
        assertBinary(new NumberValue(12), "mul", new NumberValue(3), new NumberValue(4));
        assertBinary(new NumberValue(0.75), "div", new NumberValue(3), new NumberValue(4));
    }

    public void testLogic() throws Exception {
        assertBinary(new BooleanValue(false), "and", new BooleanValue(true), new BooleanValue(false));
        assertBinary(new BooleanValue(true), "or", new BooleanValue(true), new BooleanValue(false));
        assertEquals(new BooleanValue(false), execMain(new Instruction[]{
                new NotInstruction(r("out"), b(true)),
                new PushInstruction(r("out")),
                new RetInstruction()
        }));
    }

    public void testComparisons() throws Exception {
        NumberValue three = new NumberValue(3), four = new NumberValue(4);
        assertBinary(new BooleanValue(false), "equ", three, four);
        assertBinary(new BooleanValue(true), "equ", new StringValue("a"), new StringValue("a"));
        assertBinary(new BooleanValue(true), "les", three, four);
        assertBinary(new BooleanValue(false), "gre", three, four);
        assertBinary(new BooleanValue(true), "leq", four, four);
        assertBinary(new BooleanValue(false), "geq", three, four);
    }

    public void testTypeErrorsMatchValueOperations() throws Exception {
        try {
            execMain(new Instruction[]{
                    new AddInstruction(r("out"), n(1), new ValueOperand(new StringValue("x"))),
                    new RetInstruction()
            });
            fail("expected a type error");
        } catch (TypeUnmatchedException e) {
            // expected, as from NumberValue.add
        }
        try {
            execMain(new Instruction[]{
                    new BneInstruction(n(1), n(0)),
                    new RetInstruction()
            });
            fail("a number is not a condition");
        } catch (ValueUnavailableException e) {
            // expected, as from NumberValue.booleanValue
        }
    }

    public void testUnsetRegisterReadsAsNone() throws Exception {
        assertEquals(new NoneValue(), execMain(new Instruction[]{
                new PushInstruction(r("never_set")),
                new RetInstruction()
        }));
    }

    public void testFallingOffTheEndReturnsNone() throws Exception {
        assertEquals(new NoneValue(), execMain(new Instruction[]{
                new MovInstruction(r("x"), n(1))
        }));
    }

    public void testStackOperations() throws Exception {
        assertEquals(new NumberValue(3), execMain(new Instruction[]{
                new PushInstruction(n(1)),
                new PushInstruction(n(2)),
                new PeekInstruction(r("top")),          // 2, stack unchanged
                new PopInstruction(r("a")),             // 2
                new PopInstruction(r("b")),             // 1
                new AddInstruction(r("sum"), r("a"), r("b")),
                new EquInstruction(r("same"), r("top"), r("a")),
                new BneInstruction(r("same"), n(9)),   // jump to the wrong answer if top != a
                new PushInstruction(r("sum")),
                new RetInstruction(),
                new PushInstruction(n(-1)),             // 9
                new RetInstruction()
        }));
    }

    public void testLoopWithJumps() throws Exception {
        // sum = 0; i = 0; while i < 5 { sum = sum + i; i = i + 1 }
        assertEquals(new NumberValue(10), execMain(new Instruction[]{
                new MovInstruction(r("sum"), n(0)),               // 0
                new MovInstruction(r("i"), n(0)),                 // 1
                new LesInstruction(r("c"), r("i"), n(5)),         // 2
                new BneInstruction(r("c"), n(7)),                 // 3: exit
                new AddInstruction(r("sum"), r("sum"), r("i")),   // 4
                new AddInstruction(r("i"), r("i"), n(1)),         // 5
                new GotoInstruction(n(2)),                        // 6
                new PushInstruction(r("sum")),                    // 7
                new RetInstruction()
        }));
        // BEQ jumps when true.
        assertEquals(new NumberValue(2), execMain(new Instruction[]{
                new BeqInstruction(b(true), n(3)),
                new PushInstruction(n(1)),
                new RetInstruction(),
                new PushInstruction(n(2)),                        // 3
                new RetInstruction()
        }));
    }

    public void testArraysKeepValueSemantics() throws Exception {
        // a = [none, none]; a[0] = 5; c = a (a copy); c[0] = 6; return a[0] * 10 + c[0]
        assertEquals(new NumberValue(56), execMain(new Instruction[]{
                new MovInstruction(r("a"), new ValueOperand(new ArrayValue(2))),
                new SetInstruction(r("a"), n(0), n(5)),
                new MovInstruction(r("c"), r("a")),
                new SetInstruction(r("c"), n(0), n(6)),
                new ValueAtInstruction(r("x"), r("a"), n(0)),
                new ValueAtInstruction(r("y"), r("c"), n(0)),
                new MulInstruction(r("x"), r("x"), n(10)),
                new AddInstruction(r("out"), r("x"), r("y")),
                new PushInstruction(r("out")),
                new RetInstruction()
        }));
    }

    public void testArrayConstantIsNotModifiedAcrossCalls() throws Exception {
        // fill() starts from an array literal and sets a[0]; calling it twice
        // must start from the literal again both times.
        Module module = new Module("main");
        module.defineRoutine("fill", new Routine(new Instruction[]{
                new MovInstruction(r("a"), new ValueOperand(new ArrayValue(1))),
                new ValueAtInstruction(r("before"), r("a"), n(0)),
                new SetInstruction(r("a"), n(0), n(7)),
                new PushInstruction(r("before")),
                new RetInstruction()
        }));
        module.defineRoutine("main", new Routine(new Instruction[]{
                new CallInstruction(r("fill")),
                new PopInstruction(r("first")),
                new CallInstruction(r("fill")),
                new PopInstruction(r("second")),
                new EquInstruction(r("out"), r("second"), new ValueOperand(new NoneValue())),
                new PushInstruction(r("out")),
                new RetInstruction()
        }));
        assertEquals(new BooleanValue(true), new Machine().execute(module));
    }

    public void testGenericInstructionsMixWithCompiledOnes() throws Exception {
        // STR and LEN run through their Instruction objects.
        assertEquals(new NumberValue(3), execMain(new Instruction[]{
                new AddInstruction(r("x"), n(100), n(23)),
                new StrInstruction(r("s"), r("x")),
                new LenInstruction(r("len"), r("s")),
                new PushInstruction(r("len")),
                new RetInstruction()
        }));
    }

    public void testJumpToRegisterTargetFallsBackToGeneric() throws Exception {
        // A jump whose target is a register cannot be precompiled.
        assertEquals(new NumberValue(2), execMain(new Instruction[]{
                new MovInstruction(r("target"), n(4)),
                new GotoInstruction(asValueOperand(r("target"))),
                new PushInstruction(n(1)),
                new RetInstruction(),
                new PushInstruction(n(2)),     // 4
                new RetInstruction()
        }));
    }

    // The comparison and printing formulas as NumberValue implemented them
    // before the fast paths, kept here as the reference.
    private static boolean originalCompare(String op, Double x, Double y) {
        Integer ix = x.intValue(), iy = y.intValue();
        switch (op) {
            case "equ": return ix.equals(iy) || x.equals(y);
            case "les": return ix.compareTo(iy) < 0 || x.compareTo(y) < 0;
            case "gre": return ix.compareTo(iy) > 0 || x.compareTo(y) > 0;
            case "leq": return ix.compareTo(iy) <= 0 || x.compareTo(y) <= 0;
            case "geq": return ix.compareTo(iy) >= 0 || x.compareTo(y) >= 0;
            default: throw new IllegalArgumentException(op);
        }
    }

    private static String originalString(Double x) {
        return x.equals(Double.valueOf(x.intValue())) ? Integer.toString(x.intValue()) : x.toString();
    }

    public void testNumberFastPathsKeepOriginalSemantics() throws Exception {
        double[] values = {0.0, -0.0, 1.2, 1.7, -2.5, 3, 1e10, -1e10, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        String[] ops = {"equ", "les", "gre", "leq", "geq"};
        for (double x : values) {
            assertEquals("string of " + x, originalString(x), new NumberValue(x).stringValue());
            for (double y : values) {
                for (String op : ops) {
                    Value expected = new BooleanValue(originalCompare(op, x, y));
                    // Value method and compiled fast path must both agree.
                    Value method = op.equals("equ") ? new NumberValue(x).equ(new NumberValue(y))
                            : op.equals("les") ? new NumberValue(x).les(new NumberValue(y))
                            : op.equals("gre") ? new NumberValue(x).gre(new NumberValue(y))
                            : op.equals("leq") ? new NumberValue(x).leq(new NumberValue(y))
                            : new NumberValue(x).geq(new NumberValue(y));
                    String what = op + "(" + x + ", " + y + ")";
                    assertEquals(what + " method", expected, method);
                    assertBinary(expected, op, new NumberValue(x), new NumberValue(y));
                }
                Value sum = execMain(new Instruction[]{
                        new AddInstruction(r("out"), n(x), n(y)),
                        new PushInstruction(r("out")),
                        new RetInstruction()
                });
                assertEquals("add(" + x + ", " + y + ")",
                        Double.doubleToLongBits(x + y), Double.doubleToLongBits(((NumberValue) sum).doubleValue()));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Operand<Value> asValueOperand(Operand operand) {
        return (Operand<Value>) operand;
    }
}
