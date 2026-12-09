package org.lucylang.ljvm.machine;

/**
 * Thrown when nested Lucy calls exceed {@link Machine#MAX_CALL_DEPTH}.
 * Unchecked, as it can arise from any CALL instruction.
 */
public class StackOverflowException extends java.lang.RuntimeException {
    public StackOverflowException(int maxDepth, String callTrace) {
        super("Runtime Error: stack overflow, more than " + maxDepth
                + " nested calls (raise with -Dlucy.maxCallDepth=N)\n" + callTrace);
    }
}
