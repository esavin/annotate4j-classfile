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
    /** A bootstrap method of the class library — the metafactory of the lambdas, the methods of the records — whose structure the mechanism does not read, at a call site the renaming touches. */
    public static final String BOOTSTRAP_UNSUPPORTED = "E-BOOTSTRAP-UNSUPPORTED";
    /** A method whose {@code code[]} the model can not decode: how its instructions use the references of the file is not known. */
    public static final String UNPARSABLE_CODE = "E-UNPARSABLE-CODE";
    /** The member of the hierarchy the renaming would make an override there was not: a method is renamed to the name and descriptor an ancestor or a descendant declares. */
    public static final String NAME_TAKEN_IN_HIERARCHY = "E-NAME-TAKEN-IN-HIERARCHY";
    /** The family overrides, or a virtual invocation of the space selects as, a method of a class outside the space. */
    public static final String EXTERNAL_OVERRIDE = "E-EXTERNAL-OVERRIDE";
    /** The accessor of a record component is tied by the override or the selection to other members of the space: the coordinated renaming is not of the first version. */
    public static final String RECORD_COMPONENT_FAMILY = "E-RECORD-COMPONENT-FAMILY";
    /** The methods of one name and another descriptor that the renaming of the exact family leaves behind. */
    public static final String SAME_NAME_LEFT = "W-SAME-NAME-LEFT";
    /** A field is renamed to the name an ancestor or a descendant declares: the shadowing was proved to change no target. */
    public static final String SHADOWED_FIELD = "W-SHADOWED-FIELD";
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
    /** A string constant, or the string value of an annotation, spells the old name of a renamed class and is left as it is. */
    public static final String STRING_OLD_NAME = "W-STRING-OLD-NAME";
    /** A service file of {@code META-INF/services} names a renamed class in its name or in its content; it is not rewritten. */
    public static final String SERVICE_FILE = "W-SERVICE-FILE";
    /** The {@code Main-Class} of the manifest names a renamed class; the manifest is not rewritten. */
    public static final String MANIFEST_MAIN_CLASS = "W-MANIFEST-MAIN-CLASS";
    /** An attribute of the manifest names a renamed class; the manifest is not rewritten. */
    public static final String MANIFEST_REFERENCE = "W-MANIFEST-REFERENCE";
    /** A resource names a renamed class; the resource is not rewritten. */
    public static final String RESOURCE_OLD_NAME = "W-RESOURCE-OLD-NAME";
    /** A package directive of a module descriptor — {@code exports}, {@code opens}, {@code ModulePackages} — names a package the renaming moves a class out of or into; it is not rewritten. */
    public static final String MODULE_DESCRIPTOR = "W-MODULE-DESCRIPTOR";
    /** The renaming changes a versioned class file of an output whose manifest does not say {@code Multi-Release: true}. */
    public static final String MR_MANIFEST = "W-MR-MANIFEST";
    /** A text the renaming only inspects — a manifest it can not read — is not read by the parser it was given to. */
    public static final String UNPARSABLE_RESOURCE = "W-UNPARSABLE-TEXT";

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
