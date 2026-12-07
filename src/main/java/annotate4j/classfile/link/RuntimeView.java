package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;

import java.util.List;

/**
 * One set of files a virtual machine may run a multi-release jar with (plan task 3.4): the
 * base view, or the view of a runtime {@code N}, in which every class is the newest of its
 * files not above {@code N} — the base file counts as the version 0. A file of the version
 * {@code N} is selected in the view of the runtime {@code N} and in every view above; a
 * class that exists only as versioned files has no file in the views below its lowest
 * version.
 * <p>
 * The views model the physical layout of the jar. A virtual machine reads the versioned
 * files only when the manifest says {@code Multi-Release: true}; that is the concern of
 * the jar writer, not of the linker.
 *
 * @author Eugene Savin
 */
public final class RuntimeView {

    RuntimeView() {
    }

    /**
     * The runtime of the view: 0 for the base view, else {@code N}.
     *
     * @return the runtime version
     */
    public int runtimeVersion() {
        throw new UnsupportedOperationException("RuntimeView comes with plan task 3.4");
    }

    /**
     * Whether this is the base view.
     *
     * @return {@code true} for the base view
     */
    public boolean isBase() {
        throw new UnsupportedOperationException("RuntimeView comes with plan task 3.4");
    }

    /**
     * The name of the view: {@code "base"} or {@code "runtime 17"}.
     *
     * @return the name
     */
    public String name() {
        throw new UnsupportedOperationException("RuntimeView comes with plan task 3.4");
    }

    /**
     * The file of a class the view selects.
     *
     * @param nodeName the binary name of the class, or the name of the module
     * @return the file, or {@code null} when the space does not hold the class or the view has no file for it
     */
    public ClassFileEntry effective(String nodeName) {
        throw new UnsupportedOperationException("RuntimeView comes with plan task 3.4");
    }

    /**
     * Whether the view selects the file.
     *
     * @param entry a class file of the space
     * @return {@code true} when the file is the one the view selects for its class
     */
    public boolean selects(ClassFileEntry entry) {
        throw new UnsupportedOperationException("RuntimeView comes with plan task 3.4");
    }

    /**
     * Every file the view selects, in the order of the classes of the space.
     *
     * @return the files, an immutable list
     */
    public List<ClassFileEntry> selected() {
        throw new UnsupportedOperationException("RuntimeView comes with plan task 3.4");
    }

    @Override
    public String toString() {
        throw new UnsupportedOperationException("RuntimeView comes with plan task 3.4");
    }
}
