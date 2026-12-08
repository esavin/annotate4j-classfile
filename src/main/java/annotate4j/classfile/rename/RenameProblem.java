package annotate4j.classfile.rename;

/**
 * One problem the renaming mechanism reports: what is wrong, how serious it is and where.
 * The same form as a {@code Violation} of the validator, with the code of the plan in the
 * place of the id of a rule. An {@code ERROR} blocks the application of a set of requests,
 * a {@code WARNING} does not.
 *
 * @param code     the code of the problem, {@code "W-OPAQUE-ATTRIBUTE"}
 * @param severity the level: {@code ERROR} or {@code WARNING}
 * @param message  what is wrong
 * @param location the address of the place in a class file
 * @author Eugene Savin
 */
public record RenameProblem(String code, Severity severity, String message, String location) {

    /** A custom attribute the specification does not define: its bytes may name classes and members the mechanism can not rewrite. */
    public static final String OPAQUE_ATTRIBUTE = "W-OPAQUE-ATTRIBUTE";
    /** A member whose declarations, or whose place in the hierarchy, differ between the multi-release versions of its class. */
    public static final String MR_DIVERGES = "E-MR-DIVERGES";
    /** A method whose {@code code[]} the model can not decode: how its instructions use the references of the file is not known. */
    public static final String UNPARSABLE_CODE = "E-UNPARSABLE-CODE";
    /** A request names a class, a member or a package the space does not hold. */
    public static final String UNKNOWN_TARGET = "E-UNKNOWN-TARGET";
    /** Two requests for one class disagree on the name it gets. */
    public static final String REQUEST_CONFLICT = "E-REQUEST-CONFLICT";
    /** The new name of a class is the name of a class of the space, or the new name of another request. */
    public static final String NAME_TAKEN = "E-NAME-TAKEN";

    /** The level of a problem. */
    public enum Severity {
        /** The request is refused: the mechanism can not make the renaming consistent. */
        ERROR,
        /** The request goes through, but something outside what the mechanism sees may name the old name. */
        WARNING
    }

    /**
     * Whether the problem blocks the application of a request.
     *
     * @return {@code true} for an error
     */
    public boolean isError() {
        return severity == Severity.ERROR;
    }

    @Override
    public String toString() {
        return code + " " + location + ": " + message;
    }
}
