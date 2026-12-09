package org.lucylang.ljvm.machine.instruction;

public class RefOperand extends Operand<String> {
    private static final long serialVersionUID = 1L;

    private final String ref;
    // Register slot in the frame of the routine that owns this operand,
    // assigned by Routine.validate(); -1 until then.
    private transient int slot = -1;
    private transient Object owner;

    public RefOperand(String ref) {
        this.ref = ref;
    }

    @Override
    public String getValue() {
        return this.ref;
    }

    public int getSlot() {
        return this.slot;
    }

    /**
     * Binds this operand to a register slot of the given routine.
     *
     * @throws IllegalStateException if the operand is already bound to a
     *                               different slot of another routine
     */
    public void bindSlot(Object owner, int slot) {
        if (this.owner != null && this.owner != owner && this.slot != slot) {
            throw new IllegalStateException("operand " + this.ref + " is shared between routines");
        }
        this.owner = owner;
        this.slot = slot;
    }
}
