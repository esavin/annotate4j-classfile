package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;

import java.util.List;
import java.util.Set;

/**
 * What the linker found in one class file: every {@link ReferenceSite} — the fields that
 * hold an index into the constant pool and the operands of the instructions — and, for
 * every {@code CONSTANT_Utf8_info} entry, the roles it is read in (plan tasks 3.1 and
 * 3.2).
 *
 * @author Eugene Savin
 */
public final class FileSites {

    FileSites() {
    }

    /**
     * The class file the sites are in.
     *
     * @return the entry
     */
    public ClassFileEntry entry() {
        throw new UnsupportedOperationException("FileSites comes with plan task 3.1");
    }

    /**
     * Every site of the file in a fixed order: the structures of the model as the file
     * keeps them, then the operand of each instruction after the structure that holds it.
     *
     * @return the sites, an immutable list
     */
    public List<ReferenceSite> sites() {
        throw new UnsupportedOperationException("FileSites comes with plan task 3.1");
    }

    /**
     * The roles of a {@code CONSTANT_Utf8_info} entry: the kinds of every field that
     * points at it. An entry nothing points at has no roles; an index that leads to no
     * {@code Utf8} entry has none either.
     *
     * @param utf8Index the index of the entry, from 1
     * @return the roles, an immutable set; empty when the index is not a {@code Utf8} entry anyone points at
     */
    public Set<SiteKind> roles(int utf8Index) {
        throw new UnsupportedOperationException("FileSites comes with plan task 3.1");
    }
}
