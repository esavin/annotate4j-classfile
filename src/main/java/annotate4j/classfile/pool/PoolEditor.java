package annotate4j.classfile.pool;

import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.utils.ModifiedUtf8;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The editor of the constant pool of one class file (plan task 4.1, section 4.5 of the
 * plan): the one place where an entry of the pool is changed or added. The renaming
 * mechanism — the edit plan and the {@code Renamer} of the plan's stages 5 and 6 — asks
 * it for every change of a pool; it changes no model on its own, and nothing it does
 * moves an index: an existing entry is changed in place or bypassed by a copy at the end
 * of the pool, so not one byte of a {@code code[]} array is rewritten.
 * <p>
 * One instance belongs to one {@link ClassFile}, and is created with the roles of the
 * entries of that file — what the {@linkplain FileSites reference linker} found when it
 * walked it: which fields read a {@code Utf8} entry, and in which role. A text that is
 * read in a role that is not a type can not be changed in place: a string constant that
 * spells the same bytes would change with it.
 *
 * @author Eugene Savin
 */
public final class PoolEditor {

    /**
     * The most positions a constant pool holds: {@code constant_pool_count} is a {@code u2},
     * and its value is one more than the number of entries, the index 0 being no entry (the
     * JVM specification, section 4.1).
     */
    public static final int MAX_POSITIONS = 0xFFFE;

    private final ClassFile file;
    private final FileSites sites;
    private final List<ConstantPoolItem> pool;
    private boolean changed;

    /**
     * The editor of the constant pool of a class file.
     *
     * @param file  the model of the class file
     * @param sites what the linker found in this class file: the sites and the roles of
     *              every {@code Utf8} entry of its pool
     * @throws IllegalArgumentException when the sites describe another class file
     */
    public PoolEditor(ClassFile file, FileSites sites) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(sites, "sites");
        if (sites.entry().classFile() != file) {
            throw new IllegalArgumentException("the sites describe " + location(sites) + ", not the class file given:"
                    + " the editor needs the roles of the entries of the file it edits");
        }
        this.file = file;
        this.sites = sites;
        this.pool = file.getConstantPoolList();
    }

    /**
     * The index of the {@code CONSTANT_Utf8_info} entry whose bytes are the modified UTF-8
     * of the text: the entry the pool holds, or a new one at the end of the pool. An entry
     * is found by its bytes, not by its decoded text — the bytes of a malformed entry are
     * not the encoding of the text they decode to.
     *
     * @param text the text of the entry
     * @return the index of the entry, from 1
     * @throws NullPointerException     when the text is {@code null}
     * @throws IllegalArgumentException when the text needs more than 65 535 bytes, the most
     *                                  the {@code length} of the structure can say
     */
    public int utf8(String text) {
        Objects.requireNonNull(text, "text");
        byte[] bytes = ModifiedUtf8.encode(text);
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof Utf8Info utf8 && Arrays.equals(utf8.getBytes(), bytes)) {
                return i + 1;
            }
        }
        Utf8Info entry = new Utf8Info();
        entry.setTag((byte) 1);
        entry.setBytes(bytes);
        entry.setLength((short) bytes.length);
        entry.setConstantPoolList(pool);
        pool.add(entry);
        file.setConstantPoolCount((short) (pool.size() + 1));
        changed = true;
        return pool.size();
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @param name       the name of the member
     * @param descriptor the descriptor of the member
     * @return the index of the entry
     */
    public int nameAndType(String name, String descriptor) {
        throw new UnsupportedOperationException("PoolEditor.nameAndType comes with plan task 4.1");
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @param index      the index of a {@code CONSTANT_NameAndType_info} entry
     * @param name       the name of the member
     * @param descriptor the descriptor of the member
     * @return the index of the copy
     */
    public int copyNameAndType(int index, String name, String descriptor) {
        throw new UnsupportedOperationException("PoolEditor.copyNameAndType comes with plan task 4.1");
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @param stringInfoIndex the index of a {@code CONSTANT_String_info} entry
     * @param text            the text of the copy
     * @return the index of the copy
     */
    public int copyString(int stringInfoIndex, String text) {
        throw new UnsupportedOperationException("PoolEditor.copyString comes with plan task 4.1");
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @param classIndex the index of a {@code CONSTANT_Class_info} entry
     * @param name       the binary name of the class
     */
    public void setClassName(int classIndex, String name) {
        throw new UnsupportedOperationException("PoolEditor.setClassName comes with plan task 4.1");
    }

    /**
     * Changes the text of a {@code CONSTANT_Utf8_info} entry in place: its bytes, its
     * length and its decoded text. The entry must be read as a type and as nothing else —
     * a binary name, a descriptor or a signature — and the file must have no attribute the
     * specification does not define, whose bytes may read the entry too. A text the entry
     * already decodes to changes nothing: the entry is not re-encoded, not even when its
     * bytes are not the canonical encoding of the text, and {@link #isChanged()} keeps
     * its answer.
     *
     * @param utf8Index the index of the entry, from 1
     * @param text      the new text
     * @throws NullPointerException     when the text is {@code null}
     * @throws IllegalStateException    when the index is no {@code Utf8} entry, or when the
     *                                  entry may not be changed in place
     * @throws IllegalArgumentException when the text needs more than 65 535 bytes
     */
    public void setText(int utf8Index, String text) {
        Objects.requireNonNull(text, "text");
        if (!(entry(utf8Index) instanceof Utf8Info utf8)) {
            throw new IllegalStateException("#" + utf8Index + " of " + location(sites) + " is not a CONSTANT_Utf8_info"
                    + " entry: its text can not be changed");
        }
        if (!sites.editableInPlace(utf8Index)) {
            throw new IllegalStateException(refused(utf8Index));
        }
        if (text.equals(utf8.getBytesStr())) {
            return;     // the entry already says so: a real no-op, nothing is re-encoded
        }
        byte[] bytes = ModifiedUtf8.encode(text);
        utf8.setBytes(bytes);
        utf8.setLength((short) bytes.length);
        changed = true;
    }

    /**
     * The {@code constant_pool_count} of the class file as the unsigned {@code u2} it is: one
     * more than the number of entries the pool holds. The model keeps the counter in a
     * signed {@code short}, where a full pool reads as {@code -1}.
     *
     * @return the counter, from 1 to 65 535
     */
    public int constantPoolCount() {
        return file.getConstantPoolCount() & 0xFFFF;
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @param site     the site to redirect
     * @param newIndex the index the site is to hold
     */
    public void redirect(ReferenceSite site, int newIndex) {
        throw new UnsupportedOperationException("PoolEditor.redirect comes with plan task 4.1");
    }

    /**
     * Whether an operation of this editor changed the model: an entry was added, a text
     * was changed in place. An operation that changes nothing — a lookup, a text an entry
     * already decodes to — leaves the flag as it was; the renaming mechanism marks the
     * class file as changed with the space only when the flag is set.
     *
     * @return {@code true} when the model was changed since the editor was created
     */
    public boolean isChanged() {
        return changed;
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @return the number of entries
     */
    public int positions() {
        throw new UnsupportedOperationException("PoolEditor.positions comes with plan task 4.1");
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @return the number of entries that can still be added
     */
    public int room() {
        throw new UnsupportedOperationException("PoolEditor.room comes with plan task 4.1");
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @param additions the number of entries to add
     */
    public void requireRoom(int additions) {
        throw new UnsupportedOperationException("PoolEditor.requireRoom comes with plan task 4.1");
    }

    /**
     * The pool editor comes with plan task 4.1.
     */
    public void undo() {
        throw new UnsupportedOperationException("PoolEditor.undo comes with plan task 4.1");
    }

    /** The entry of the pool at an index, or {@code null} when the index is 0, past the end, or a placeholder. */
    private ConstantPoolItem entry(int index) {
        return index >= 1 && index <= pool.size() ? pool.get(index - 1) : null;
    }

    /** Why an entry may not be changed in place. */
    private String refused(int utf8Index) {
        StringBuilder message = new StringBuilder("#" + utf8Index + " of " + location(sites));
        for (RenameProblem problem : sites.problems()) {
            if (problem.code().equals(RenameProblem.OPAQUE_ATTRIBUTE)) {
                return message.append(" can not be changed in place: ").append(problem.message()).toString();
            }
        }
        Set<SiteKind> roles = sites.roles(utf8Index);
        if (roles.isEmpty()) {
            return message.append(" is read by nothing in the file: there is no type site to point at another text")
                    .toString();
        }
        return message.append(" is read as ").append(roles).append(", and not only as a type: a change in place would"
                + " change what the other readers see. The entry is copied, and the type sites are pointed at the copy")
                .toString();
    }

    private static String location(FileSites sites) {
        return sites.entry().binaryName() + "@" + (sites.entry().version() == 0 ? "base" : sites.entry().version());
    }
}
