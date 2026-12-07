package annotate4j.classfile.link;

/**
 * A member by its owner, its name and its descriptor — and, for a member of the class
 * space, by the multi-release file it is declared in. The logical key of a member is
 * {@code owner#name:descriptor}; the physical key of a declaration in a file adds the
 * identity of the file: {@code owner@base#name:descriptor} or {@code owner@17#name:descriptor}.
 * A member of a class outside the space has the logical form.
 *
 * @param owner       the binary name of the class or the interface
 * @param name        the name
 * @param descriptor  the descriptor
 * @param entryVersion the multi-release version of the file that declares it: 0 for the base
 *                    file, {@code N} for the file of the version {@code N}, {@link #LOGICAL}
 *                    when no file is named
 * @author Eugene Savin
 */
public record MemberKey(String owner, String name, String descriptor, int entryVersion) implements Comparable<MemberKey> {

    /** No file named: the logical key, or a member of a class outside the space. */
    public static final int LOGICAL = -1;

    /**
     * The logical key of a member.
     *
     * @param owner      the binary name of the class or the interface
     * @param name       the name
     * @param descriptor the descriptor
     * @return {@code owner#name:descriptor}
     */
    public static MemberKey of(String owner, String name, String descriptor) {
        return new MemberKey(owner, name, descriptor, LOGICAL);
    }

    /**
     * Whether the key names a file of the class space.
     *
     * @return {@code true} for a physical key
     */
    public boolean isPhysical() {
        throw new UnsupportedOperationException("MemberKey comes with plan task 3.4");
    }

    /**
     * The key without the file: the logical key of the member.
     *
     * @return the logical key
     */
    public MemberKey logical() {
        throw new UnsupportedOperationException("MemberKey comes with plan task 3.4");
    }

    /**
     * The key of the declaration of the member in a file of the class space.
     *
     * @param version the multi-release version of the file, 0 for the base file
     * @return the physical key
     */
    public MemberKey in(int version) {
        throw new UnsupportedOperationException("MemberKey comes with plan task 3.4");
    }

    /**
     * Whether the member is a field: its descriptor is a field descriptor.
     *
     * @return {@code true} for a field
     */
    public boolean isField() {
        throw new UnsupportedOperationException("MemberKey comes with plan task 3.4");
    }

    @Override
    public int compareTo(MemberKey other) {
        throw new UnsupportedOperationException("MemberKey comes with plan task 3.4");
    }

    @Override
    public String toString() {
        throw new UnsupportedOperationException("MemberKey comes with plan task 3.4");
    }
}
