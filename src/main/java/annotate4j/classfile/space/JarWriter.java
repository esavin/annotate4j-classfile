package annotate4j.classfile.space;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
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
        Path temporary = temporaryFile(target);
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temporary))) {
            for (StoredEntry entry : entries) {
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

        /** Moves the finished temporary file to the destination. */
        default void moveIntoPlace(Path temporary, Path destination) throws IOException {
            JarWriter.moveIntoPlace(temporary, destination);
        }
    }

    /** Gives the writer its hook; the tests inject their failures with it. */
    JarWriter hook(Hook hook) {
        this.hook = Objects.requireNonNull(hook, "hook");
        return this;
    }

    /**
     * Moves the finished temporary file to the destination: atomically when the file
     * system can, otherwise by a replace in the same directory.
     */
    static void moveIntoPlace(Path temporary, Path destination) throws IOException {
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException noAtomicMove) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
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
