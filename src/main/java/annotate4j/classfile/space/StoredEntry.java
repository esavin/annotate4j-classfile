package annotate4j.classfile.space;

import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Optional;

/**
 * One entry of a source of a {@link ClassSpace} as it was stored: a resource, a directory
 * entry of a jar, or — as a {@link ClassFileEntry} — a class file. The entry is what
 * {@link JarWriter} needs to write the source back: the path the entry came under, its
 * bytes as they were, the time and the comment of the entry, and where it comes from. An
 * entry is a layer over the model, not a field of it: a class file entry holds its
 * {@link annotate4j.classfile.structure.ClassFile}, and the model does not know that it
 * has a path.
 * <p>
 * The order of the entries of a space is the pair ({@link #sourceSequence()},
 * {@link #ordinal()}): the sources in the order they were added, the entries of one
 * source in the order of the source — the central directory of a jar, the sorted relative
 * paths of a directory.
 * <p>
 * A model added by hand ({@link ClassSpace#addClass(String,
 * annotate4j.classfile.structure.ClassFile)}) is an entry without a source, without an
 * original path and without original bytes: it is written from its model under its
 * canonical path. A directory entry has no bytes.
 *
 * @author Eugene Savin
 */
public class StoredEntry {

    private final Path source;
    private final String originalPath;
    private final int sourceSequence;
    private final int ordinal;
    private final boolean directory;
    private final byte[] originalBytes;
    private final FileTime lastModifiedTime;
    private final String comment;
    private final int method;

    StoredEntry(Path source, String originalPath, int sourceSequence, int ordinal, boolean directory,
                byte[] originalBytes, FileTime lastModifiedTime, String comment, int method) {
        this.source = source;
        this.originalPath = originalPath;
        this.sourceSequence = sourceSequence;
        this.ordinal = ordinal;
        this.directory = directory;
        this.originalBytes = originalBytes;
        this.lastModifiedTime = lastModifiedTime;
        this.comment = comment;
        this.method = method;
    }

    /**
     * The source the entry comes from — the jar, the directory or the class file — or
     * empty for a model added by hand.
     *
     * @return the source of the entry
     */
    public Optional<Path> source() {
        return Optional.ofNullable(source);
    }

    /**
     * The path the entry was stored under in its source: the name of the zip entry, the
     * relative path of a file of a directory (with {@code /}), the file name of a single
     * class file. {@code null} for a model added by hand. A class file is kept under this
     * path even when it differs from its class name, as long as the class keeps its name.
     *
     * @return the original path, or {@code null}
     */
    public String originalPath() {
        return originalPath;
    }

    /**
     * The path the entry is written under by {@link JarWriter}: the original path of an
     * entry that keeps the name of its class, the canonical path
     * ({@code <binary name>.class}) of a class that was renamed or added by hand.
     *
     * @return the path of the entry in the output jar
     */
    public String outputPath() {
        return originalPath;
    }

    /**
     * The sources of a space are numbered in the order they were added, from 0; this is
     * the number of the source of the entry.
     *
     * @return the sequence number of the source
     */
    public int sourceSequence() {
        return sourceSequence;
    }

    /**
     * The position of the entry in its source, from 0.
     *
     * @return the ordinal of the entry in its source
     */
    public int ordinal() {
        return ordinal;
    }

    /**
     * Whether this is a directory entry of a jar — a name that ends with {@code /} and
     * holds no bytes.
     *
     * @return {@code true} for a directory entry
     */
    public boolean isDirectory() {
        return directory;
    }

    /**
     * Whether this entry is a class file, that is an instance of {@link ClassFileEntry}.
     *
     * @return {@code true} for a class file
     */
    public boolean isClassFile() {
        return this instanceof ClassFileEntry;
    }

    /**
     * The bytes of the entry as they were read from the source; a copy, the entry keeps
     * its own. {@code null} for a directory entry and for a model added by hand.
     *
     * @return the original bytes, or {@code null}
     */
    public byte[] originalBytes() {
        return originalBytes == null ? null : originalBytes.clone();
    }

    /**
     * The last modified time of the entry as the source kept it, or {@code null} when the
     * source does not say (a model added by hand).
     *
     * @return the time of the entry, or {@code null}
     */
    public FileTime lastModifiedTime() {
        return lastModifiedTime;
    }

    /**
     * The comment of the zip entry, or {@code null} when it has none.
     *
     * @return the comment, or {@code null}
     */
    public String comment() {
        return comment;
    }

    /**
     * How the entry was compressed in its source: {@link java.util.zip.ZipEntry#STORED} or
     * {@link java.util.zip.ZipEntry#DEFLATED}; {@code -1} when the source does not say —
     * the file of a directory.
     *
     * @return the compression method, or {@code -1}
     */
    public int method() {
        return method;
    }

    /** The original bytes without a copy: for the writer, which only reads them. */
    final byte[] bytes() {
        return originalBytes;
    }

    /**
     * Where the entry comes from, for the messages of the space: {@code <source>!<path>}
     * of an entry of a source, {@code <path> (added by hand)} of a model.
     *
     * @return the address of the entry
     */
    public String location() {
        if (source != null) {
            return source + "!" + originalPath;
        }
        return originalPath == null ? "(added by hand)" : originalPath + " (added by hand)";
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " " + location();
    }
}
