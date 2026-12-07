package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    private final int runtimeVersion;
    /** The file the view selects for each class of the space that has one, in the order of the classes. */
    private final Map<String, ClassFileEntry> effective;

    RuntimeView(ClassSpace space, int runtimeVersion) {
        this.runtimeVersion = runtimeVersion;
        Map<String, ClassFileEntry> selected = new LinkedHashMap<String, ClassFileEntry>();
        for (ClassNode node : space.classes()) {
            ClassFileEntry newest = null;
            for (ClassFileEntry file : node.files()) {
                if (file.version() <= runtimeVersion) {
                    newest = file;     // the files of a node are by ascending version
                }
            }
            if (newest != null) {
                selected.put(node.name(), newest);
            }
        }
        this.effective = Collections.unmodifiableMap(selected);
    }

    /**
     * The runtime of the view: 0 for the base view, else {@code N}.
     *
     * @return the runtime version
     */
    public int runtimeVersion() {
        return runtimeVersion;
    }

    /**
     * Whether this is the base view.
     *
     * @return {@code true} for the base view
     */
    public boolean isBase() {
        return runtimeVersion == 0;
    }

    /**
     * The name of the view: {@code "base"} or {@code "runtime 17"}.
     *
     * @return the name
     */
    public String name() {
        return isBase() ? "base" : "runtime " + runtimeVersion;
    }

    /**
     * The file of a class the view selects.
     *
     * @param nodeName the binary name of the class, or the name of the module
     * @return the file, or {@code null} when the space does not hold the class or the view has no file for it
     */
    public ClassFileEntry effective(String nodeName) {
        return effective.get(nodeName);
    }

    /**
     * Whether the view selects the file.
     *
     * @param entry a class file of the space
     * @return {@code true} when the file is the one the view selects for its class
     */
    public boolean selects(ClassFileEntry entry) {
        return entry != null && effective.get(entry.binaryName()) == entry;
    }

    /**
     * Every file the view selects, in the order of the classes of the space.
     *
     * @return the files, an immutable list
     */
    public List<ClassFileEntry> selected() {
        return Collections.unmodifiableList(new ArrayList<ClassFileEntry>(effective.values()));
    }

    @Override
    public String toString() {
        return name();
    }
}
