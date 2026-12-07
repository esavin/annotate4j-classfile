package annotate4j.classfile.link;

import annotate4j.classfile.rename.RenameProblem;

import java.util.List;

/**
 * A member of a class of the space as the renaming may address it (plan task 3.4): by the
 * owner, the name and the descriptor, without saying which multi-release file. The member
 * is {@link Status#FOUND} when its declarations in the files of the class agree — or there
 * is one — and {@link Status#DIVERGES} when they do not: descriptors, flags, or the
 * superclass and the interfaces of the class, which decide what the member overrides and
 * resolves to, differ between the files; the renaming then refuses the request with
 * {@code E-MR-DIVERGES} rather than pick a file (decision D15 of the plan).
 *
 * @param owner        the binary name of the class
 * @param name         the name of the member
 * @param descriptor   the descriptor of the member
 * @param status       whether the member exists and its declarations agree
 * @param declarations the declarations of the member in the files of the class, by ascending version
 * @param problems     one {@code E-MR-DIVERGES} per file for a divergence; empty otherwise
 * @author Eugene Savin
 */
public record LogicalMember(String owner, String name, String descriptor, Status status, List<Declaration> declarations,
                            List<RenameProblem> problems) {

    /** Whether the member exists and its declarations agree across the versions of its class. */
    public enum Status {
        /** The member is declared, and its declarations agree. */
        FOUND,
        /** No file of the class declares the member, or the space does not hold the class. */
        NOT_FOUND,
        /** The files of the class declare the member differently. */
        DIVERGES
    }

    /**
     * The logical key of the member.
     *
     * @return {@code owner#name:descriptor}
     */
    public MemberKey key() {
        return MemberKey.of(owner, name, descriptor);
    }
}
