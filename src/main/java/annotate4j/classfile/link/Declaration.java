package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;

/**
 * A field or a method declared in a file of the class space: the physical key of the
 * member, the file, its flags and its position in the {@code fields} or the
 * {@code methods} table of the file, from 1.
 *
 * @param key         the physical key of the member
 * @param entry       the file that declares it
 * @param accessFlags the {@code access_flags} of the member
 * @param position    its position in the table of the file, from 1
 * @author Eugene Savin
 */
public record Declaration(MemberKey key, ClassFileEntry entry, int accessFlags, int position) {

    /**
     * Whether the member is a field.
     *
     * @return {@code true} for a field
     */
    public boolean isField() {
        return key.isField();
    }

    /**
     * Whether the member has the given flag or flags set.
     *
     * @param flag the flag or flags
     * @return {@code true} when every bit is set
     */
    public boolean has(int flag) {
        return AccessFlags.has(accessFlags, flag);
    }
}
