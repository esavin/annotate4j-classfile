package annotate4j.classfile.link;

/**
 * An instruction that invokes a method — {@code invokevirtual}, {@code invokespecial},
 * {@code invokestatic} or {@code invokeinterface} — with the member reference its operand
 * addresses (plan task 3.4). For {@code invokevirtual} and {@code invokeinterface} the
 * method is <b>selected</b> for the run-time class of the object on the stack
 * ({@link Selection}); for the other two the resolved method is the method invoked.
 *
 * @param site       the operand of the instruction
 * @param mnemonic   {@code invokevirtual}, {@code invokespecial}, {@code invokestatic} or {@code invokeinterface}
 * @param owner      the binary name of the class the reference names
 * @param name       the name of the method
 * @param descriptor the descriptor of the method
 * @author Eugene Savin
 */
public record Invocation(ReferenceSite site, String mnemonic, String owner, String name, String descriptor) {

    /**
     * Whether the invocation selects a method for the run-time class of the object:
     * {@code invokevirtual} and {@code invokeinterface} do.
     *
     * @return {@code true} for a virtual invocation
     */
    public boolean isVirtual() {
        return mnemonic.equals("invokevirtual") || mnemonic.equals("invokeinterface");
    }

    /**
     * The logical key of the method the reference names.
     *
     * @return {@code owner#name:descriptor}
     */
    public MemberKey member() {
        return MemberKey.of(owner, name, descriptor);
    }

    @Override
    public String toString() {
        return mnemonic + " " + member() + " at " + site.location();
    }
}
