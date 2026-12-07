package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;

import java.util.List;

/**
 * What a symbolic reference to a member means in one runtime view (plan task 3.4): the
 * result of the lookup of the JVM specification, section 5.4.3, in the hierarchy of that
 * view, and where the declaration was found.
 * <p>
 * A lookup finds one declaration ({@link Status#RESOLVED}); or a set of declarations the
 * specification lets a virtual machine choose from arbitrarily — several abstract methods
 * of superinterfaces, none more specific than the others ({@link Status#CANDIDATES}), which
 * the linker keeps as a set rather than choosing one; or nothing ({@link Status#UNRESOLVED}),
 * with the reason: the member is not declared, the owner is not what the rule needs — an
 * interface for a method reference, a class for an interface method reference — or the
 * lookup met a class the provider does not know, so it can not tell.
 *
 * @param view       the view whose hierarchy was used
 * @param entry      the file that holds the reference
 * @param poolIndex  the index of the {@code CONSTANT_Fieldref_info}, {@code CONSTANT_Methodref_info} or {@code CONSTANT_InterfaceMethodref_info}
 * @param kind       the kind of the reference
 * @param owner      the binary name of the class the reference names
 * @param name       the name of the member
 * @param descriptor the descriptor of the member
 * @param origin     where the member the reference names is declared — the four outcomes of the audit of the plan
 * @param status     the outcome of the lookup
 * @param targets    the declarations found: one for {@link Status#RESOLVED}, several for {@link Status#CANDIDATES}, none otherwise
 * @param reason     why the lookup did not resolve, or {@code null}
 * @author Eugene Savin
 */
public record Resolution(RuntimeView view, ClassFileEntry entry, int poolIndex, RefKind kind, String owner, String name,
                         String descriptor, Origin origin, Status status, List<MemberKey> targets, String reason) {

    /**
     * Where the member a reference names is declared. The four outcomes of the audit of
     * the plan, section 3.1, counted over the base files of an artifact; a property of the
     * reference and of the space, not of the order in which the rules of the specification
     * find a declaration — {@link #targets()} is the result of those rules.
     */
    public enum Origin {
        /** The class the reference names declares the member. */
        DECLARED_IN_OWNER,
        /**
         * The class the reference names is in the space, and one of its ancestors in the
         * space declares the member — whether or not the lookup stops there: a method a
         * superclass outside the space declares is found before one an interface inside
         * the space declares, and the reference still names a member the space declares.
         */
        DECLARED_IN_ANCESTOR,
        /** The class the reference names is not in the space. */
        EXTERNAL_OWNER,
        /**
         * The class the reference names is in the space, but nothing in the space declares
         * the member: it is declared by an ancestor outside the space, or nowhere.
         */
        EXTERNAL_ANCESTOR
    }

    /** The outcome of the lookup. */
    public enum Status {
        /** Exactly one declaration was found. */
        RESOLVED,
        /** The specification lets a virtual machine choose arbitrarily among these declarations; the linker keeps them all. */
        CANDIDATES,
        /** Nothing was found, or the lookup can not tell. */
        UNRESOLVED
    }

    /**
     * The logical key of the member the reference names.
     *
     * @return {@code owner#name:descriptor}
     */
    public MemberKey member() {
        return MemberKey.of(owner, name, descriptor);
    }

    /**
     * Whether the owner of the reference is a file the view selects.
     *
     * @return {@code true} when the class the reference names is in the space
     */
    public boolean ownerIsInternal() {
        return origin == Origin.DECLARED_IN_OWNER || origin == Origin.DECLARED_IN_ANCESTOR
                || origin == Origin.EXTERNAL_ANCESTOR;
    }
}
