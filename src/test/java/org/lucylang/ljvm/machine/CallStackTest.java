package org.lucylang.ljvm.machine;

import junit.framework.TestCase;
import org.lucylang.ljvm.generator.ModuleCodeGenerator;
import org.lucylang.ljvm.machine.module.Module;
import org.lucylang.ljvm.parser.Lexer;
import org.lucylang.ljvm.parser.Parser;
import org.lucylang.ljvm.type.TypeUnmatchedException;
import org.lucylang.ljvm.value.NumberValue;

import java.io.StringReader;

/**
 * Calls run on the machine's own call stack rather than the Java stack.
 */
public class CallStackTest extends TestCase {
    private static final String DOWN =
            "package \"main\"\n" +
            "func down(n) {\n" +
            "    if n == 0 {\n" +
            "        return 0\n" +
            "    }\n" +
            "    return down(n - 1) + 1\n" +
            "}\n";

    private static Module compile(String src) throws Exception {
        Parser parser = new Parser();
        org.lucylang.ljvm.node.Module ast = parser.parseModule(new Lexer(new StringReader(src)));
        return new ModuleCodeGenerator().visitModule(ast);
    }

    public void testDeepRecursionDoesNotUseJavaStack() throws Exception {
        // Far beyond what nested Java calls could reach with a default stack.
        Module module = compile(DOWN + "func main() {\n    return down(200000)\n}\n");
        Machine vm = new Machine();
        assertEquals(new NumberValue(200000), vm.execute(module));
        assertFalse(vm.hasFrame());
        assertEquals(0, vm.memoryStack.size());
    }

    public void testExceedingMaxDepthIsALucyError() throws Exception {
        int n = Machine.MAX_CALL_DEPTH + 1;
        Module module = compile(DOWN + "func main() {\n    return down(" + n + ")\n}\n");
        Machine vm = new Machine();
        try {
            vm.execute(module);
            fail("expected a stack overflow");
        } catch (StackOverflowException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("stack overflow"));
            assertTrue(e.getMessage(), e.getMessage().contains("more call(s) of main::down"));
        }
        assertFalse(vm.hasFrame());
    }

    public void testErrorInNestedCallUnwindsAndMachineIsReusable() throws Exception {
        Module bad = compile(
                "package \"main\"\n" +
                "func inner(x) {\n    return x + \"oops\"\n}\n" +
                "func outer(x) {\n    return inner(x) * 2\n}\n" +
                "func main() {\n    return outer(1)\n}\n");
        Machine vm = new Machine();
        try {
            vm.execute(bad);
            fail("expected a type error");
        } catch (TypeUnmatchedException e) {
            // expected
        }
        assertFalse(vm.hasFrame());

        vm.reset();
        Module good = compile(DOWN + "func main() {\n    return down(10)\n}\n");
        assertEquals(new NumberValue(10), vm.execute(good));
    }
}
