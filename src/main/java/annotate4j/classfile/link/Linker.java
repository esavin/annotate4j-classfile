package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;

import java.util.List;

/**
 * The reference linker of the renaming mechanism: built once over a class space, it
 * changes no model and answers what the renaming asks — where every index into the
 * constant pool is stored, in which roles every text is read, and what every reference
 * means. The linker is built for one state of the space, the one with the
 * {@link #versionStamp()} it was created at: a change of the space invalidates it, and
 * {@link ClassSpace#linker()} gives the linker of the current stamp.
 * <p>
 * The linker is created only when the site table covers the whole type graph of the model
 * ({@link SiteTable#check()}).
 *
 * @author Eugene Savin
 */
public final class Linker {

    /**
     * The linker of a space; the classes the space does not hold are read from the
     * platform of the running virtual machine.
     *
     * @param space the class space
     * @throws IllegalStateException when the site table does not cover the type graph of the model
     */
    public Linker(ClassSpace space) {
        throw new UnsupportedOperationException("Linker comes with plan task 3.1");
    }

    /**
     * The space the linker was built over.
     *
     * @return the space
     */
    public ClassSpace space() {
        throw new UnsupportedOperationException("Linker comes with plan task 3.1");
    }

    /**
     * The version stamp of the space when the linker was created: the number the
     * renaming compares with {@link ClassSpace#versionStamp()} to know whether the
     * linker is still current.
     *
     * @return the stamp
     */
    public long versionStamp() {
        throw new UnsupportedOperationException("Linker comes with plan task 3.1");
    }

    /**
     * Every class file of the space — the files of the nodes, base files and versioned
     * files alike — in the order of the entries of the space.
     *
     * @return the class file entries, an immutable list
     */
    public List<ClassFileEntry> files() {
        throw new UnsupportedOperationException("Linker comes with plan task 3.1");
    }

    /**
     * The sites and the roles of one class file of the space.
     *
     * @param entry a class file of the space
     * @return what the linker found in the file
     * @throws IllegalArgumentException when the entry is not a class file of the space
     */
    public FileSites file(ClassFileEntry entry) {
        throw new UnsupportedOperationException("Linker comes with plan task 3.1");
    }
}
