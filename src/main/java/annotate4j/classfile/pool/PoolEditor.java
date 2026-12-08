package annotate4j.classfile.pool;

import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.structure.ClassFile;

/**
 * The pool editor comes with plan task 4.1.
 *
 * @author Eugene Savin
 */
public final class PoolEditor {

    /**
     * The pool editor of a class file comes with plan task 4.1.
     *
     * @param file  the model of the class file
     * @param sites what the linker found in the file: the roles of every entry of its pool
     */
    public PoolEditor(ClassFile file, FileSites sites) {
        throw new UnsupportedOperationException("PoolEditor comes with plan task 4.1");
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @param text the text of the entry
     * @return the index of the entry
     */
    public int utf8(String text) {
        throw new UnsupportedOperationException("PoolEditor.utf8 comes with plan task 4.1");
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
     * The pool editor comes with plan task 4.1.
     *
     * @param utf8Index the index of the entry
     * @param text      the new text
     */
    public void setText(int utf8Index, String text) {
        throw new UnsupportedOperationException("PoolEditor.setText comes with plan task 4.1");
    }

    /**
     * The pool editor comes with plan task 4.1.
     *
     * @return the counter
     */
    public int constantPoolCount() {
        throw new UnsupportedOperationException("PoolEditor.constantPoolCount comes with plan task 4.1");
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
     * The pool editor comes with plan task 4.1.
     *
     * @return whether the model was changed
     */
    public boolean isChanged() {
        throw new UnsupportedOperationException("PoolEditor.isChanged comes with plan task 4.1");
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
}
