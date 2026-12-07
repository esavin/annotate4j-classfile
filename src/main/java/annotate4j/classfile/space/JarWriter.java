package annotate4j.classfile.space;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.jar.Manifest;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes a {@link ClassSpace} to a jar, entry by entry: every class file, resource and
 * directory entry of the space under its {@link StoredEntry#outputPath()}, in the order of
 * {@link ClassSpace#entries()}. What is written is what the space holds — an entry that was
 * not changed is written from its original bytes, a changed class file and a class added
 * by hand from their models — so that a space that was only read writes its source back
 * equal to itself.
 * <p>
 * <b>What is promised.</b> The names of the entries and their order, the unpacked content
 * of every entry, the last modified time (to the second, the precision of the extended
 * timestamp field of a zip), the comment of an entry, and which entries are directories.
 * Not promised: the compression method (kept when the source says it), the extra fields,
 * the platform attributes, the archive comment, the exact compressed bytes.
 * <p>
 * <b>Nothing partial.</b> A changed class file is serialized into a buffer of its own
 * before its entry is started, so a model that cannot be written leaves no half entry.
 * The jar is written to a temporary file next to the destination and moved into place
 * only when it is complete — atomically when the file system can, with a plain replace
 * otherwise. When anything fails, the temporary file is gone and a destination that
 * existed still holds what it held.
 *
 * @author Eugene Savin
 */
public final class JarWriter {

    /** Where the manifest of a jar lives. */
    private static final String MANIFEST = "META-INF/MANIFEST.MF";

    /** The directory the entries of a signature live in. */
    private static final String META_INF = "META-INF/";

    private final ClassSpace space;
    private Hook hook = new Hook() {
    };

    /**
     * @param space the space to write
     */
    public JarWriter(ClassSpace space) {
        this.space = Objects.requireNonNull(space, "space");
    }

    /**
     * Writes the space to a jar. The directory of the destination must exist; an existing
     * file is replaced only after the new one is complete.
     *
     * @param destination the jar to write
     * @return what the writer found worth reporting
     * @throws IOException         when the jar cannot be written
     * @throws FieldWriteException when a changed model cannot be written
     */
    public JarWriteReport write(Path destination) throws IOException, FieldWriteException {
        Path target = destination.toAbsolutePath().normalize();
        List<StoredEntry> entries = space.entries();
        List<JarWriteReport.Problem> problems = new ArrayList<JarWriteReport.Problem>();
        List<StoredEntry> written = entries;
        int changed = countChangedClassFiles(entries);
        if (changed > 0) {
            // the signature of the source covers class files that are no longer what was signed
            written = new ArrayList<StoredEntry>(entries.size());
            for (StoredEntry entry : entries) {
                if (isSignatureFile(entry.outputPath())) {
                    problems.add(new JarWriteReport.Problem(JarWriteReport.SIGNATURES_REMOVED, "the entry of a signature"
                            + " is not carried over: " + changed + " class " + (changed == 1 ? "file" : "files")
                            + " changed or " + (changed == 1 ? "was" : "were") + " added, the jar is written unsigned and"
                            + " the manifest with its digests is not rewritten", entry.outputPath()));
                } else {
                    written.add(entry);
                }
            }
        }
        checkOutputPaths(written);
        int versioned = countVersionedClassFiles(entries);
        if (versioned > 0 && !saysMultiRelease(entries)) {
            problems.add(new JarWriteReport.Problem(JarWriteReport.MULTI_RELEASE_MANIFEST, "the jar holds " + versioned
                    + " versioned class " + (versioned == 1 ? "entry" : "entries") + " under " + MultiReleasePaths.PREFIX
                    + ", but its manifest does not say Multi-Release: true: a virtual machine reads the base files only;"
                    + " the manifest is not rewritten", manifestPath(entries)));
        }
        Path temporary = temporaryFile(target);
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temporary))) {
            for (StoredEntry entry : written) {
                byte[] content = content(entry);
                out.putNextEntry(zipEntry(entry, content));
                out.write(content);
                out.closeEntry();
                hook.afterEntry(entry);
            }
        } catch (IOException | FieldWriteException | RuntimeException failure) {
            discard(temporary, failure);
            throw failure;
        }
        try {
            hook.moveIntoPlace(temporary, target);
        } catch (IOException | RuntimeException failure) {
            discard(temporary, failure);
            throw failure;
        }
        return new JarWriteReport(problems);
    }

    /** The seam of the tests: what happens after an entry, and how the finished file is moved into place. */
    interface Hook {

        /** Called after an entry of the jar was written to the temporary file. */
        default void afterEntry(StoredEntry entry) throws IOException {
        }

        /**
         * The first attempt to move the finished file: the atomic move, which never leaves
         * the destination half old and half new.
         */
        default void atomicMove(Path temporary, Path destination) throws IOException {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }

        /**
         * Moves the finished temporary file to the destination: atomically when the file
         * system can, otherwise by a replace in the same directory.
         */
        default void moveIntoPlace(Path temporary, Path destination) throws IOException {
            try {
                atomicMove(temporary, destination);
            } catch (AtomicMoveNotSupportedException noAtomicMove) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /** Gives the writer its hook; the tests inject their failures with it. */
    JarWriter hook(Hook hook) {
        this.hook = Objects.requireNonNull(hook, "hook");
        return this;
    }

    /**
     * The preflight of the writer, before a destination or a temporary file exists: no two
     * entries under one path, and the path of every class file reads back as a file of the
     * same multi-release version. The space checks both when it attaches entries; a
     * rename through the models can change a path afterwards, so the writer checks again.
     */
    private static void checkOutputPaths(List<StoredEntry> entries) throws ClassSpaceException {
        Map<String, StoredEntry> firsts = new HashMap<String, StoredEntry>();
        for (StoredEntry entry : entries) {
            if (entry instanceof ClassFileEntry file) {
                OutputPaths.checkMultiRelease(file);
            }
            StoredEntry first = firsts.putIfAbsent(entry.outputPath(), entry);
            if (first != null) {
                throw new ClassSpaceException("two entries would be written under the path '" + entry.outputPath()
                        + "': " + first.location() + " and " + entry.location());
            }
        }
    }

    /**
     * How many class files were changed or added by hand — the class files the signature of
     * the source, if there is one, no longer covers.
     */
    private static int countChangedClassFiles(List<StoredEntry> entries) {
        int changed = 0;
        for (StoredEntry entry : entries) {
            if (entry instanceof ClassFileEntry file && (file.isChanged() || entry.bytes() == null)) {
                changed++;
            }
        }
        return changed;
    }

    /**
     * Whether a path is the path of an entry of a signature, as a virtual machine sees
     * one: a direct child of {@code META-INF/} whose name — without regard to case —
     * starts with {@code SIG-} or ends with {@code .SF}, {@code .RSA}, {@code .DSA} or
     * {@code .EC}. A file with such a name anywhere else is an ordinary file.
     */
    static boolean isSignatureFile(String path) {
        String upper = path.toUpperCase(Locale.ROOT);
        if (!upper.startsWith(META_INF)) {
            return false;
        }
        String name = upper.substring(META_INF.length());
        if (name.isEmpty() || name.indexOf('/') >= 0) {
            return false;
        }
        return name.startsWith("SIG-") || name.endsWith(".SF") || name.endsWith(".RSA") || name.endsWith(".DSA")
                || name.endsWith(".EC");
    }

    /** How many class files of the output are versioned entries of a multi-release layout. */
    private static int countVersionedClassFiles(List<StoredEntry> entries) {
        int versioned = 0;
        for (StoredEntry entry : entries) {
            if (entry instanceof ClassFileEntry file && file.version() > 0) {
                versioned++;
            }
        }
        return versioned;
    }

    /**
     * Whether the manifest of the output makes the jar a multi-release jar: the main
     * attribute {@code Multi-Release} of its {@code META-INF/MANIFEST.MF}. A jar without a
     * manifest, or with one that cannot be read, does not.
     */
    private static boolean saysMultiRelease(List<StoredEntry> entries) {
        for (StoredEntry entry : entries) {
            if (!entry.isClassFile() && MANIFEST.equals(entry.outputPath()) && entry.bytes() != null) {
                try {
                    String value = new Manifest(new ByteArrayInputStream(entry.bytes())).getMainAttributes().getValue("Multi-Release");
                    return value != null && Boolean.parseBoolean(value.trim());
                } catch (IOException malformed) {
                    return false;
                }
            }
        }
        return false;
    }

    private static String manifestPath(List<StoredEntry> entries) {
        for (StoredEntry entry : entries) {
            if (MANIFEST.equals(entry.outputPath())) {
                return MANIFEST;
            }
        }
        return "(no manifest)";
    }

    /** The bytes of the entry as they are written: the original bytes, or the dump of a changed model. */
    private static byte[] content(StoredEntry entry) throws FieldWriteException {
        byte[] original = entry.bytes();
        if (!(entry instanceof ClassFileEntry file) || (original != null && !file.isChanged())) {
            return original == null ? new byte[0] : original;
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(original == null ? 4096 : original.length + 1024);
        new EntrySizeDumpBuilder(buffer).dump(file.classFile());
        return buffer.toByteArray();
    }

    private static ZipEntry zipEntry(StoredEntry entry, byte[] content) {
        ZipEntry zipEntry = new ZipEntry(entry.outputPath());
        int method = entry.method() == ZipEntry.STORED ? ZipEntry.STORED : ZipEntry.DEFLATED;
        zipEntry.setMethod(method);
        if (method == ZipEntry.STORED) {
            CRC32 crc = new CRC32();
            crc.update(content);
            zipEntry.setSize(content.length);
            zipEntry.setCompressedSize(content.length);
            zipEntry.setCrc(crc.getValue());
        }
        FileTime time = entry.lastModifiedTime();
        if (time != null) {
            zipEntry.setLastModifiedTime(time);
        }
        if (entry.comment() != null) {
            zipEntry.setComment(entry.comment());
        }
        return zipEntry;
    }

    /**
     * A new, empty file next to the destination, under a name of its own; created with
     * the default permissions of a new file, not with those of a private temporary file.
     */
    private static Path temporaryFile(Path destination) throws IOException {
        Path directory = destination.getParent();
        String name = "." + destination.getFileName() + ".";
        for (int attempt = 0; attempt < 100; attempt++) {
            Path candidate = directory.resolve(name + Long.toHexString(ThreadLocalRandom.current().nextLong()) + ".tmp");
            try {
                return Files.createFile(candidate);
            } catch (FileAlreadyExistsException taken) {
                // another attempt with another name
            }
        }
        throw new IOException("no free name for the temporary file of " + destination);
    }

    private static void discard(Path temporary, Throwable failure) {
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException couldNotDelete) {
            failure.addSuppressed(couldNotDelete);
        }
    }
}
