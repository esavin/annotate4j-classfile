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
    /** The new name is not a binary name a class file can spell. */
    public static final String NAME_INVALID = "E-NAME-INVALID";
    /** The constant pool of a file can not hold the entries the renaming would add: {@code constant_pool_count} is a {@code u2}. */
    public static final String POOL_OVERFLOW = "E-POOL-OVERFLOW";
    /** A text the renaming derives — a descriptor, a signature, a name — needs more than 65 535 bytes in modified UTF-8, the most a {@code CONSTANT_Utf8_info} structure can hold. */
    public static final String UTF8_TOO_LONG = "E-UTF8-TOO-LONG";
    /** A text a site of a changed file holds as a descriptor or a signature, which the grammar of its kind does not read. */
    public static final String UNPARSABLE_TEXT = "E-UNPARSABLE-TEXT";
    /** A name the mechanism does not give: a module descriptor is never renamed. */
    public static final String RESERVED_NAME = "E-RESERVED-NAME";
    /** Something outside the class files finds the class by its name: a serialized stream names a {@code Serializable} class by its name. */
    public static final String LOOKED_UP_BY_NAME = "W-LOOKED-UP-BY-NAME";
    /** An access that the files had before the renaming is not permitted after it: a class, a member, a nest or a sealed class of another run-time package (sections 5.4.4, 5.4.3.5, 4.10.1.8 and 5.3.5). */
    public static final String ACCESS_BROKEN = "E-ACCESS-BROKEN";
    /** A move changes which methods with default access override one another (section 5.4.5). */
    public static final String OVERRIDE_CHANGED = "E-OVERRIDE-CHANGED";
    /** What a class outside the space declares can not be told: the provider does not know it. */
    public static final String EXTERNAL_UNKNOWN = "W-EXTERNAL-UNKNOWN";
    /** A reference resolves to another declaration after the renaming than the renaming expects (section 4.4.6 of the plan). */
    public static final String RESOLUTION_CHANGED = "E-RESOLUTION-CHANGED";
    /** A set of candidates a virtual machine may choose from changes its members, or stops being a set (section 4.4.6 of the plan). */
    public static final String AMBIGUOUS_RESOLUTION = "E-AMBIGUOUS-RESOLUTION";
    /** A virtual invocation selects another method on a run-time class of the space after the renaming (section 4.4.6 of the plan). */
    public static final String SELECTION_CHANGED = "E-SELECTION-CHANGED";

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
