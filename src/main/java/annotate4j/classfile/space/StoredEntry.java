package annotate4j.classfile.space;

import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Optional;

/**
 * One entry of a source of a {@link ClassSpace} as it was stored: a resource, a directory
 * entry, or — as a {@link ClassFileEntry} — a class file. Signatures for the red tests of
 * plan task 1.1.
 *
 * @author Eugene Savin
 */
public class StoredEntry {

    StoredEntry() {
    }

    public Optional<Path> source() {
        throw new UnsupportedOperationException();
    }

    public String originalPath() {
        throw new UnsupportedOperationException();
    }

    public String outputPath() {
        throw new UnsupportedOperationException();
    }

    public int sourceSequence() {
        throw new UnsupportedOperationException();
    }

    public int ordinal() {
        throw new UnsupportedOperationException();
    }

    public boolean isDirectory() {
        throw new UnsupportedOperationException();
    }

    public boolean isClassFile() {
        throw new UnsupportedOperationException();
    }

    public byte[] originalBytes() {
        throw new UnsupportedOperationException();
    }

    public FileTime lastModifiedTime() {
        throw new UnsupportedOperationException();
    }

    public String comment() {
        throw new UnsupportedOperationException();
    }

    public int method() {
        throw new UnsupportedOperationException();
    }
}
