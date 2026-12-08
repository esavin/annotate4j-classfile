package annotate4j.classfile.space;

import annotate4j.classfile.link.Linker;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The class space: every class file of a set of sources in one space of nodes and
 * entries, where the classes see each other. The sources are jars (multi-release or not),
 * directories and single class files, read with the loader of the project; a model can be
 * added by hand. A <b>node</b> ({@link ClassNode}) is one logical class or module, keyed
 * by the binary name of the class — as {@code this_class} spells it — or, for a module
 * descriptor, by the real name of the module; a <b>file</b> ({@link ClassFileEntry}) is
 * one physical version of a node; a <b>resource</b> ({@link StoredEntry}) is any other
 * entry of a source.
 * <p>
 * <b>The space owns its models.</b> After a source is added the space owns the mutable
 * {@code ClassFile} of every entry; {@link #classes()}, {@link ClassNode#files()} and
 * {@link #entries()} are read-only. A change of a model is not seen by the space until it
 * is announced with {@link #markChanged(ClassFileEntry)}, which advances the
 * {@link #versionStamp()} — the number every cached analysis of the space compares its
 * stamp with; a class renamed through its model is announced with
 * {@link #renameNode(String, String)}. Changing a model by hand without announcing it is
 * not supported: it bypasses the stamp and the flag that makes the jar writer write the
 * model.
 * <p>
 * <b>Adding a source is all or nothing.</b> {@link #add} and {@link #addClasses} read and
 * check the whole source before anything is attached; when the source fails — a class
 * file the model cannot read, a duplicate class, a colliding path — the space is exactly
 * as it was.
 * <pre>
 * ClassSpace space = ClassSpace.load(Path.of("app.jar"));
 * ClassNode node = space.node("com/x/Foo");
 * ClassFileEntry base = node.base().orElseThrow();
 * ClassFile model = base.classFile();
 * </pre>
 *
 * @author Eugene Savin
 */
public final class ClassSpace {

    /** The nodes by name, in the order the names first appeared in the sources. */
    private final Map<String, ClassNode> nodes = new LinkedHashMap<String, ClassNode>();
    /** Every entry — class file, resource, directory entry — in the order of its source. */
    private final List<StoredEntry> entries = new ArrayList<StoredEntry>();
    private final List<StoredEntry> entriesView = Collections.unmodifiableList(entries);
    private final Collection<ClassNode> classesView = Collections.unmodifiableCollection(nodes.values());
    /** The sequence number of the source added last; the next one gets {@code lastSequence + 1}. */
    private int lastSequence = -1;
    private long versionStamp;
    /** The linker of the space at {@link #versionStamp}, built on demand. */
    private Linker linker;

    /** An empty space. */
    public ClassSpace() {
    }

    /**
     * An empty space with the source added: the same as {@code new ClassSpace().add(source)}.
     *
     * @param source a {@code .jar} or {@code .zip} file, a directory, or a {@code .class} file
     * @return the space holding the classes and the resources of the source
     * @throws IOException            when the source cannot be read
     * @throws FieldReadException     when a class file of the source cannot be read; the
     *                                message names the entry
     * @throws ClassSpaceException    when the source cannot become part of a space
     */
    public static ClassSpace load(Path source) throws IOException, FieldReadException, ClassSpaceException {
        return new ClassSpace().add(source);
    }

    /**
     * Adds a source to the space: its classes, its resources and its directory entries.
     * A directory is searched recursively for class files; its other files are resources
     * under their relative paths. The source is read and checked as a whole first; when
     * it fails, the space is as it was.
     *
     * @param source a {@code .jar} or {@code .zip} file, a directory, or a {@code .class} file
     * @return this space
     * @throws IOException            when the source cannot be read
     * @throws FieldReadException     when a class file of the source cannot be read; the
     *                                message names the entry
     * @throws ClassSpaceException    when the source cannot become part of the space: a
     *                                class or a module the space already holds, two files
     *                                of one multi-release version of a class, two entries
     *                                that would be written under one path
     */
    public ClassSpace add(Path source) throws IOException, FieldReadException, ClassSpaceException {
        return addSource(source, true);
    }

    /**
     * Adds only the class files of a source: the resources, the manifest and the directory
     * entries are left out. Several jars can be put into one space this way without
     * colliding on their manifests.
     *
     * @param source a {@code .jar} or {@code .zip} file, a directory, or a {@code .class} file
     * @return this space
     * @throws IOException            when the source cannot be read
     * @throws FieldReadException     when a class file of the source cannot be read; the
     *                                message names the entry
     * @throws ClassSpaceException    when the source cannot become part of the space
     */
    public ClassSpace addClasses(Path source) throws IOException, FieldReadException, ClassSpaceException {
        return addSource(source, false);
    }

    private ClassSpace addSource(Path source, boolean withResources)
            throws IOException, FieldReadException, ClassSpaceException {
        Objects.requireNonNull(source, "source");
        Path path = source.toAbsolutePath().normalize();
        int sequence = lastSequence + 1;
        List<StoredEntry> read = new SourceReader(path, sequence, withResources).read();
        attach(read, sequence);
        return this;
    }

    /**
     * Adds a class to the space by hand: the model becomes the base file of the node of
     * the class, and the space owns it — the very object given here, not a copy. The name
     * must be the class the model declares.
     *
     * @param binaryName the binary name of the class, or the name of the module
     * @param file       the model of the class file
     * @return this space
     * @throws IllegalArgumentException when the model does not declare a class of that name
     * @throws ClassSpaceException      when the space already holds the class, or when the
     *                                  canonical path of the class is taken by another entry
     */
    public ClassSpace addClass(String binaryName, ClassFile file) throws ClassSpaceException {
        Objects.requireNonNull(binaryName, "binaryName");
        Objects.requireNonNull(file, "file");
        int sequence = lastSequence + 1;
        ClassFileEntry entry = ClassFileEntry.added(binaryName, file, sequence);
        attach(List.of(entry), sequence);
        return this;
    }

    /**
     * Adds a class file of a multi-release version to the space by hand: the model becomes
     * the base file of the node of the class for the version 0, or its file of the version
     * {@code N} — 9 or above — the way a jar gives one file per version.
     *
     * @param binaryName the binary name of the class
     * @param version    the multi-release version: 0 for the base file
     * @param file       the model of the class file
     * @return this space
     * @throws IllegalArgumentException when the version is neither 0 nor a number of 9 or above
     * @throws ClassSpaceException      when the space already holds a file of that version of the class
     */
    public ClassSpace addClass(String binaryName, int version, ClassFile file) throws ClassSpaceException {
        Objects.requireNonNull(binaryName, "binaryName");
        Objects.requireNonNull(file, "file");
        if (version != 0 && version < 9) {
            throw new IllegalArgumentException("the multi-release version of a class file is 0 for the base file or a number of 9"
                    + " or above for a file under META-INF/versions/N/, not " + version);
        }
        int sequence = lastSequence + 1;
        ClassFileEntry entry = ClassFileEntry.added(binaryName, file, version, sequence);
        attach(List.of(entry), sequence);
        return this;
    }

    /**
     * The node of a class or a module.
     *
     * @param name the binary name of the class, or the name of the module
     * @return the node, or {@code null} when the space does not hold it
     */
    public ClassNode node(String name) {
        return nodes.get(name);
    }

    /**
     * Every node of the space — classes and modules — in the order the names first
     * appeared in the sources. Read-only.
     *
     * @return the nodes of the space
     */
    public Collection<ClassNode> classes() {
        return classesView;
    }

    /**
     * Every entry of the space — class files, resources, directory entries — in the order
     * of the sources and, within a source, in the order of the source: the order the jar
     * writer keeps. Read-only.
     *
     * @return the entries of the space
     */
    public List<StoredEntry> entries() {
        return entriesView;
    }

    /**
     * The entry a path was stored under: a resource by its relative path, a class file by
     * the path it came with. A class that was added by hand has no original path.
     *
     * @param path the path of the entry in its source
     * @return the entry, or empty when the space holds none under the path
     */
    public Optional<StoredEntry> entry(String path) {
        Objects.requireNonNull(path, "path");
        for (StoredEntry entry : entries) {
            if (path.equals(entry.originalPath())) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /**
     * The version stamp of the space: a number that grows by one with every change — a
     * source added, a class added by hand, a model marked as changed. An analysis cached
     * over the space compares its stamp with this one to know whether it is still current.
     * An empty space has the stamp 0.
     *
     * @return the stamp
     */
    public long versionStamp() {
        return versionStamp;
    }

    /**
     * Announces that the model of a class file of this space was changed: the entry is
     * written from its model from now on, not from its original bytes, and the stamp of
     * the space advances. The model is not compared with anything — the caller says it
     * changed it — and calling this again for the same entry is allowed.
     *
     * @param entry a class file of this space
     * @throws IllegalArgumentException when the entry does not belong to this space
     */
    public void markChanged(ClassFileEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (!entries.contains(entry)) {
            throw new IllegalArgumentException(entry.location() + " does not belong to the space");
        }
        entry.markChanged();
        versionStamp++;
    }

    /**
     * Announces that the class of a node was renamed through its models: every file of
     * the node must already declare the new name — the renaming mechanism changes the
     * {@code this_class} entry of every file first and announces the node afterwards.
     * From now on the node is found under the new name and under no other; it keeps its
     * place among the nodes and its files; the stamp of the space advances. A module can
     * not be renamed: its name is the name of the module it declares.
     *
     * @param oldName the name the node is found under
     * @param newName the name every file of the node declares
     * @throws IllegalArgumentException when the space holds no class under the old name,
     *                                  when it holds a node under the new name, or when a
     *                                  file of the node does not declare the new name
     */
    public void renameNode(String oldName, String newName) {
        Objects.requireNonNull(oldName, "oldName");
        Objects.requireNonNull(newName, "newName");
        ClassNode node = nodes.get(oldName);
        if (node == null || node.isModule()) {
            throw new IllegalArgumentException("the space holds no class named " + oldName);
        }
        if (oldName.equals(newName)) {
            return;
        }
        if (nodes.containsKey(newName)) {
            throw new IllegalArgumentException("the space holds a node named " + newName + " already: " + nodes.get(newName));
        }
        for (ClassFileEntry file : node.files()) {
            if (!newName.equals(file.binaryName())) {
                throw new IllegalArgumentException("the " + kind(file) + " of " + file.location() + " declares "
                        + file.binaryName() + ", not the new name " + newName + ": every file of the class must declare"
                        + " the new name before its node is renamed");
            }
        }
        // the node keeps its place among the nodes: the map is rebuilt with the one key changed
        List<Map.Entry<String, ClassNode>> order = new ArrayList<Map.Entry<String, ClassNode>>(nodes.entrySet());
        nodes.clear();
        for (Map.Entry<String, ClassNode> entry : order) {
            nodes.put(entry.getKey().equals(oldName) ? newName : entry.getKey(), entry.getValue());
        }
        node.rename(newName);
        versionStamp++;
    }

    private static String kind(ClassFileEntry file) {
        return file.isModule() ? "module descriptor" : "class";
    }

    /**
     * The reference linker of the space: the index of every place a name is written and
     * of what every reference means, built for the current {@link #versionStamp()} and
     * cached until the space changes. The linker changes nothing; the renaming mechanism
     * asks it what to change.
     *
     * @return the linker of the space at its current stamp
     * @throws IllegalStateException when the site table of the linker does not cover the model
     */
    public Linker linker() {
        Linker current = linker;
        if (current == null || current.versionStamp() != versionStamp) {
            current = new Linker(this);
            linker = current;
        }
        return current;
    }

    /**
     * Writes the space to a jar: every entry under its {@link StoredEntry#outputPath()},
     * in the order of {@link #entries()}. Unchanged entries are written from their
     * original bytes; a changed class file and a class added by hand from their models.
     *
     * @param jar the file to write; an existing file is replaced only after the new one
     *            is complete
     * @return what the writer found worth reporting
     * @throws IOException         when the file cannot be written
     * @throws FieldWriteException when a changed model cannot be written
     */
    public JarWriteReport write(Path jar) throws IOException, FieldWriteException {
        return new JarWriter(this).write(jar);
    }

    /**
     * Checks the new entries against each other and against the space, then attaches them
     * in one change: nothing is attached unless everything passes.
     */
    private void attach(List<StoredEntry> added, int sequence) throws ClassSpaceException {
        if (added.isEmpty()) {
            return;
        }
        Map<String, StoredEntry> byPath = new HashMap<String, StoredEntry>();
        for (StoredEntry entry : entries) {
            byPath.put(entry.outputPath(), entry);
        }
        Map<String, ClassFileEntry> byClassAndVersion = new HashMap<String, ClassFileEntry>();
        for (StoredEntry entry : added) {
            if (entry instanceof ClassFileEntry file) {
                // the path the file would be written under must read back as a file of the same version
                OutputPaths.checkMultiRelease(file);
            }
            if (entry instanceof ClassFileEntry file) {
                String key = file.binaryName() + "#" + file.version();
                ClassFileEntry first = byClassAndVersion.get(key);
                if (first == null) {
                    ClassNode node = nodes.get(file.binaryName());
                    first = node == null ? null : node.file(file.version());
                }
                if (first != null) {
                    throw new ClassSpaceException((file.isModule() ? "the module " : "the class ") + file.binaryName()
                            + " is in the space twice: " + first.location() + " and " + file.location() + " are both "
                            + (file.version() == 0 ? "its base file" : "its file of version " + file.version()));
                }
                byClassAndVersion.put(key, file);
            }
            StoredEntry collision = byPath.putIfAbsent(entry.outputPath(), entry);
            if (collision != null) {
                throw new ClassSpaceException("two entries would be written under the path '" + entry.outputPath()
                        + "': " + collision.location() + " and " + entry.location());
            }
        }
        for (StoredEntry entry : added) {
            if (entry instanceof ClassFileEntry file) {
                nodes.computeIfAbsent(file.binaryName(), name -> new ClassNode(name, file.isModule())).add(file);
            }
            entries.add(entry);
        }
        lastSequence = sequence;
        versionStamp++;
    }
}
