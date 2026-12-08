package annotate4j.classfile.space;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;

/**
 * A node of the {@link ClassSpace}: one logical class — or one module — with its physical
 * files. The node is keyed by the binary name of the class ({@code this_class}), or, for
 * a module descriptor, by the real name of the module: the {@code this_class} of a
 * descriptor is always {@code module-info}, which would be one key for every module.
 * <p>
 * A class of a multi-release jar has one file per version: the base file and the files
 * under {@code META-INF/versions/N/}. {@link #files()} gives them with the base file
 * first and the versioned files by ascending version; a class that exists only as
 * versioned files has no base file.
 *
 * @author Eugene Savin
 */
public final class ClassNode {

    private String name;
    private final boolean module;
    /** The files of the node by multi-release version: 0 is the base file. */
    private final TreeMap<Integer, ClassFileEntry> files = new TreeMap<Integer, ClassFileEntry>();

    ClassNode(String name, boolean module) {
        this.name = name;
        this.module = module;
    }

    /**
     * The name of the node: the binary name of the class, or the real name of the module.
     * The name of a class follows a renaming of the class through its models, announced
     * by the space with {@link ClassSpace#renameNode(String, String)}.
     *
     * @return the key of the node in the space
     */
    public String name() {
        return name;
    }

    /**
     * Whether the node is a module descriptor.
     *
     * @return {@code true} for a module
     */
    public boolean isModule() {
        return module;
    }

    /**
     * The files of the node: the base file first when there is one, then the versioned
     * files by ascending version.
     *
     * @return the files, an immutable list
     */
    public List<ClassFileEntry> files() {
        return List.copyOf(files.values());
    }

    /**
     * The base file of the node — the file that is not under {@code META-INF/versions/} —
     * or empty for a class that exists only as versioned files.
     *
     * @return the base file, or empty
     */
    public Optional<ClassFileEntry> base() {
        return Optional.ofNullable(files.get(0));
    }

    /**
     * The multi-release version of a file of the node: 0 for the base file.
     *
     * @param file a file of the node
     * @return the version of the file, or empty when the file does not belong to the node
     */
    public OptionalInt version(ClassFileEntry file) {
        for (Map.Entry<Integer, ClassFileEntry> entry : files.entrySet()) {
            if (entry.getValue() == file) {
                return OptionalInt.of(entry.getKey());
            }
        }
        return OptionalInt.empty();
    }

    /**
     * The {@code access_flags} of a file of the node as an unsigned value: the files of
     * one class may differ — a class that is {@code final} in one version of a
     * multi-release jar and not in another.
     *
     * @param file a file of the node
     * @return the flags of the file, an unsigned {@code u2}
     * @throws IllegalArgumentException when the file does not belong to the node
     */
    public int accessFlags(ClassFileEntry file) {
        if (version(file).isEmpty()) {
            throw new IllegalArgumentException(file.location() + " is not a file of the class " + name);
        }
        return file.classFile().getAccessFlag() & 0xFFFF;
    }

    /** The file of the node for a multi-release version, or {@code null} when the node has none. */
    ClassFileEntry file(int version) {
        return files.get(version);
    }

    /** Adds a file to the node; the space has checked before that the version is free. */
    void add(ClassFileEntry entry) {
        files.put(entry.version(), entry);
    }

    /** Gives the node the name its files declare now; the space has checked before that they all declare it. */
    void rename(String name) {
        this.name = name;
    }

    @Override
    public String toString() {
        return (module ? "module " : "class ") + name + " " + files.keySet();
    }
}
