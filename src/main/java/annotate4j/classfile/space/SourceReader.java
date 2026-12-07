package annotate4j.classfile.space;

import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Reads one source of a {@link ClassSpace} into its entries before anything is attached
 * to the space: the entries of a jar in the order of its central directory, the files of
 * a directory in the order of their relative paths, one class file. Every class file is
 * read with the loader of the project, and every failure names the entry it comes from,
 * so that the space can refuse the source as a whole and stay as it was.
 *
 * @author Eugene Savin
 */
final class SourceReader {

    private final Path source;
    private final int sequence;
    private final boolean withResources;

    /**
     * @param source        the jar or zip file, the directory or the class file to read
     * @param sequence      the sequence number the source gets in the space
     * @param withResources whether resources and directory entries are read; {@code false}
     *                      for {@link ClassSpace#addClasses}, which takes the class files only
     */
    SourceReader(Path source, int sequence, boolean withResources) {
        this.source = source;
        this.sequence = sequence;
        this.withResources = withResources;
    }

    /**
     * Reads the source into its entries, in the order of the source.
     *
     * @return the entries; empty for a directory without files
     * @throws NoSuchFileException   when the source does not exist
     * @throws FieldReadException    when a class file cannot be read; the message names the entry
     * @throws ClassSpaceException   when the source is of no known kind
     * @throws IOException           when the source cannot be read
     */
    List<StoredEntry> read() throws IOException, FieldReadException, ClassSpaceException {
        if (Files.isDirectory(source)) {
            return readDirectory();
        }
        if (!Files.exists(source)) {
            throw new NoSuchFileException(source.toString());
        }
        String fileName = source.getFileName() == null ? "" : source.getFileName().toString();
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".jar") || name.endsWith(".zip")) {
            return readJar();
        }
        if (name.endsWith(".class")) {
            return List.of(classFile(fileName, 0, Files.readAllBytes(source), Files.getLastModifiedTime(source), null, -1));
        }
        throw new ClassSpaceException(source + " is neither a jar or zip file, a directory nor a class file");
    }

    /** The files of the directory by their relative paths, {@code /}-separated and sorted; a class file is read. */
    private List<StoredEntry> readDirectory() throws IOException, FieldReadException, ClassSpaceException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(source)) {
            files = walk.filter(Files::isRegularFile).map(source::relativize).sorted().toList();
        }
        List<StoredEntry> entries = new ArrayList<StoredEntry>();
        int ordinal = 0;
        for (Path relative : files) {
            String path = relative.toString().replace(FileSystems.getDefault().getSeparator(), "/");
            Path file = source.resolve(relative);
            byte[] bytes = Files.readAllBytes(file);
            FileTime time = Files.getLastModifiedTime(file);
            if (path.endsWith(".class")) {
                entries.add(classFile(path, ordinal, bytes, time, null, -1));
            } else if (withResources) {
                entries.add(resource(path, ordinal, bytes, time, null, -1));
            }
            ordinal++;
        }
        return entries;
    }

    /**
     * The entries of a jar in the order of its central directory: the directory entries, the
     * class files, and — unless only the classes are wanted — the resources.
     */
    private List<StoredEntry> readJar() throws IOException, FieldReadException, ClassSpaceException {
        List<StoredEntry> entries = new ArrayList<StoredEntry>();
        try (ZipFile zip = openJar()) {
            int ordinal = 0;
            for (ZipEntry zipEntry : Collections.list(zip.entries())) {
                String path = zipEntry.getName();
                if (zipEntry.isDirectory()) {
                    if (withResources) {
                        entries.add(new StoredEntry(source, path, sequence, ordinal, true, null,
                                zipEntry.getLastModifiedTime(), zipEntry.getComment(), zipEntry.getMethod()));
                    }
                } else {
                    byte[] bytes = read(zip, zipEntry, path);
                    if (path.endsWith(".class")) {
                        entries.add(classFile(path, ordinal, bytes, zipEntry));
                    } else if (withResources) {
                        entries.add(new StoredEntry(source, path, sequence, ordinal, false, bytes,
                                zipEntry.getLastModifiedTime(), zipEntry.getComment(), zipEntry.getMethod()));
                    }
                }
                ordinal++;
            }
        }
        return entries;
    }

    private StoredEntry resource(String path, int ordinal, byte[] bytes, FileTime time, String comment, int method) {
        return new StoredEntry(source, path, sequence, ordinal, false, bytes, time, comment, method);
    }

    /** Opens the source as a zip file; one that is no zip file is refused with a message of its own. */
    private ZipFile openJar() throws ClassSpaceException {
        try {
            return new ZipFile(source.toFile());
        } catch (ZipException e) {
            throw new ClassSpaceException(source + " is not a jar or zip file that can be read: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new ClassSpaceException(source + " cannot be opened as a jar: " + e.getMessage(), e);
        }
    }

    /** The content of one entry; an entry that cannot be read is named in the message. */
    private static byte[] read(ZipFile zip, ZipEntry zipEntry, String path) throws IOException, ClassSpaceException {
        try (InputStream in = zip.getInputStream(zipEntry)) {
            return in.readAllBytes();
        } catch (ZipException e) {
            throw new ClassSpaceException("the entry '" + path + "' of " + zip.getName() + " cannot be read: " + e.getMessage(), e);
        }
    }

    /**
     * Reads a class file of a jar: the model from its bytes, the multi-release version from
     * its path, the name of the node from the model.
     */
    private ClassFileEntry classFile(String path, int ordinal, byte[] bytes, ZipEntry zipEntry)
            throws FieldReadException, ClassSpaceException {
        return classFile(path, ordinal, bytes, zipEntry.getLastModifiedTime(), zipEntry.getComment(), zipEntry.getMethod());
    }

    /**
     * Reads a class file: the model is loaded from the bytes, the multi-release version is
     * taken from the path, and the name of the node — the binary name of the class or the
     * name of the module — is taken from the model.
     */
    private ClassFileEntry classFile(String path, int ordinal, byte[] bytes, FileTime time, String comment, int method)
            throws FieldReadException, ClassSpaceException {
        ClassFile model;
        try {
            model = (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(bytes)).load();
        } catch (FieldReadException e) {
            throw new FieldReadException("the entry '" + path + "' of " + source
                    + " is not a class file the model can read: " + e.getMessage(), e);
        }
        boolean module = ClassNames.isModule(model);
        String name = module ? ClassNames.moduleName(model) : ClassNames.className(model);
        if (name == null || name.isEmpty()) {
            throw new ClassSpaceException("the entry '" + path + "' of " + source + " does not name "
                    + (module ? "its module: Module.module_name_index leads nowhere in the constant pool"
                    : "its class: this_class leads nowhere in the constant pool"));
        }
        int version = MultiReleasePaths.classVersion(path, source + "!" + path);
        return new ClassFileEntry(source, path, sequence, ordinal, bytes, time, comment, method, model, version, module, name);
    }
}
