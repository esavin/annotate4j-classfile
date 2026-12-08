package annotate4j.classfile.space;

import annotate4j.classfile.structure.ClassFile;

import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

/**
 * A class file of a {@link ClassSpace}: the entry of a source together with the model
 * that was read from its bytes, or the model that was added by hand. The model is the one
 * the space owns — {@link ClassSpace#addClass} keeps the very object it was given, and the
 * loader creates one model per entry — and it is mutable: the renaming mechanism changes
 * a class through its model and marks the entry as changed with
 * {@link ClassSpace#markChanged(ClassFileEntry)}, which is the only way a change becomes
 * visible to the space.
 * <p>
 * The multi-release version is 0 for the base file of a class and {@code N} for a file
 * under {@code META-INF/versions/N/} of a jar (the JVM specification, section 4.1; JEP
 * 238): one logical class, several physical files.
 *
 * @author Eugene Savin
 */
public final class ClassFileEntry extends StoredEntry {

    /** The flag of a class file that declares a module (the JVM specification, section 4.1). */
    static final int ACC_MODULE = 0x8000;

    private final ClassFile classFile;
    private final int version;
    private final boolean module;
    private final String originalBinaryName;
    private boolean changed;

    ClassFileEntry(Path source, String originalPath, int sourceSequence, int ordinal, byte[] originalBytes,
                   FileTime lastModifiedTime, String comment, int method, ClassFile classFile, int version,
                   boolean module, String binaryName) {
        super(source, originalPath, sourceSequence, ordinal, false, originalBytes, lastModifiedTime, comment, method);
        this.classFile = classFile;
        this.version = version;
        this.module = module;
        this.originalBinaryName = binaryName;
    }

    /**
     * The model of the class file, as it was read or as it was added.
     *
     * @return the model
     */
    public ClassFile classFile() {
        return classFile;
    }

    /**
     * The multi-release version of the file: 0 for the base file, {@code N} for the file
     * of the version {@code N}.
     *
     * @return the version, 0 for the base file
     */
    public int version() {
        return version;
    }

    /**
     * The name of the node the file belongs to: the binary name of its class — as
     * {@code this_class} spells it — or, for a module descriptor, the real name of the
     * module. Read from the model every time, so a renaming of the class through its model
     * is seen here.
     *
     * @return the binary name of the class, or the name of the module
     * @throws IllegalStateException when the model no longer names its class
     */
    public String binaryName() {
        String name = module ? ClassNames.moduleName(classFile) : ClassNames.className(classFile);
        if (name == null) {
            throw new IllegalStateException("the model of " + location() + " no longer names its class or its module");
        }
        return name;
    }

    /**
     * Whether the file is a module descriptor: a class file with the {@code ACC_MODULE}
     * flag, whose node is named by the name of the module it declares.
     *
     * @return {@code true} for a module descriptor
     */
    public boolean isModule() {
        return module;
    }

    /**
     * Whether the model was changed since the entry joined the space — marked with
     * {@link ClassSpace#markChanged(ClassFileEntry)}. A changed class is written from its
     * model; an unchanged one from its original bytes.
     *
     * @return {@code true} when the model was changed
     */
    public boolean isChanged() {
        return changed;
    }

    /**
     * The path the entry is written under by {@link JarWriter}. A module descriptor keeps
     * its original path — the name {@code module-info.class} in the root of the jar or
     * under {@code META-INF/versions/N/} is what a virtual machine looks for. Any other
     * class keeps its original path as long as it keeps the name of its class — even when
     * the path is not the canonical one and even when only its content changed — and gets
     * its canonical path, {@code <binary name>.class} or
     * {@code META-INF/versions/N/<binary name>.class}, when its name changed or when it
     * was added by hand.
     *
     * @return the path of the entry in the output jar
     */
    @Override
    public String outputPath() {
        return outputPathUnder(binaryName());
    }

    /**
     * The path the entry would be written under if its class had the given binary name:
     * what {@link #outputPath()} gives with that name in the model. The renaming mechanism
     * checks the paths of the output of a set of requests before it changes a model.
     *
     * @param binaryName the binary name the class would have
     * @return the path the entry would be written under
     */
    public String outputPathUnder(String binaryName) {
        if (originalPath() == null || (!module && !binaryName.equals(originalBinaryName))) {
            StringBuilder path = new StringBuilder();
            if (version > 0) {
                path.append(MultiReleasePaths.PREFIX).append(version).append('/');
            }
            if (module) {
                path.append("module-info");
            } else {
                path.append(binaryName);
            }
            return path.append(".class").toString();
        }
        return originalPath();
    }

    /**
     * An entry for a model added by hand: the model becomes the base file of the node of
     * the class it declares.
     *
     * @param binaryName the name the caller says the class has
     * @param file       the model
     * @param sequence   the sequence number the entry gets in the space
     * @return the entry
     * @throws IllegalArgumentException when the model does not declare a class of that name
     */
    static ClassFileEntry added(String binaryName, ClassFile file, int sequence) {
        return added(binaryName, file, 0, sequence);
    }

    /**
     * An entry for a model added by hand as the file of a multi-release version of the
     * node of the class it declares: the base file for the version 0.
     *
     * @param binaryName the name the caller says the class has
     * @param file       the model
     * @param version    the multi-release version, 0 for the base file
     * @param sequence   the sequence number the entry gets in the space
     * @return the entry
     * @throws IllegalArgumentException when the model does not declare a class of that name
     */
    static ClassFileEntry added(String binaryName, ClassFile file, int version, int sequence) {
        boolean module = ClassNames.isModule(file);
        String name = module ? ClassNames.moduleName(file) : ClassNames.className(file);
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("the model does not name " + (module
                    ? "its module: Module.module_name_index leads nowhere in the constant pool"
                    : "its class: this_class leads nowhere in the constant pool"));
        }
        if (!name.equals(binaryName)) {
            throw new IllegalArgumentException("the model declares " + (module ? "the module " : "the class ")
                    + name + ", not " + binaryName);
        }
        return new ClassFileEntry(null, null, sequence, 0, null, null, null, -1, file, version, module, name);
    }

    /** Marks the model as changed: the one who may is the space, in {@link ClassSpace#markChanged}. */
    void markChanged() {
        changed = true;
    }
}
