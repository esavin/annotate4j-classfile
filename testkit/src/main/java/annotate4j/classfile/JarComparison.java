package annotate4j.classfile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * An independent comparison of two jars at the level the jar writer of the class space
 * promises (plan task 1.2): the names of the entries and their order, the unpacked content
 * of every entry, the last modified time to the second, the comment, and which entries are
 * directories. What is not compared is what the writer does not promise: the compression
 * method, the extra fields, the archive comment, the exact compressed bytes. The comparison
 * uses nothing of the writer — it reads both files with {@link ZipFile}.
 *
 * @author Eugene Savin
 */
public final class JarComparison {

    private JarComparison() {
    }

    /**
     * @param expected the jar the entries of which are the reference
     * @param actual   the jar to compare with it
     * @return the differences in the order of the entries; empty when the jars are equal at
     * the promised level
     * @throws IOException when one of the jars cannot be read
     */
    public static List<String> differences(Path expected, Path actual) throws IOException {
        List<String> differences = new ArrayList<String>();
        try (ZipFile left = new ZipFile(expected.toFile()); ZipFile right = new ZipFile(actual.toFile())) {
            List<ZipEntry> expectedEntries = entries(left);
            List<ZipEntry> actualEntries = entries(right);
            if (expectedEntries.size() != actualEntries.size()) {
                differences.add(expectedEntries.size() + " entries expected, " + actualEntries.size() + " found");
            }
            for (int i = 0; i < Math.min(expectedEntries.size(), actualEntries.size()); i++) {
                ZipEntry a = expectedEntries.get(i);
                ZipEntry b = actualEntries.get(i);
                if (!a.getName().equals(b.getName())) {
                    differences.add("entry #" + i + ": expected " + a.getName() + ", found " + b.getName());
                    continue;
                }
                if (a.isDirectory() != b.isDirectory()) {
                    differences.add(a.getName() + ": a directory on one side, a file on the other");
                    continue;
                }
                if (!a.isDirectory() && !java.util.Arrays.equals(content(left, a), content(right, b))) {
                    differences.add(a.getName() + ": the content differs (" + a.getSize() + " and " + b.getSize() + " bytes)");
                }
                if (second(a) != second(b)) {
                    differences.add(a.getName() + ": the time differs, " + a.getLastModifiedTime() + " and " + b.getLastModifiedTime());
                }
                if (!Objects.equals(a.getComment(), b.getComment())) {
                    differences.add(a.getName() + ": the comment differs, " + a.getComment() + " and " + b.getComment());
                }
            }
        }
        return differences;
    }

    /**
     * The names of the entries of a jar, in the order of its central directory.
     *
     * @param jar the jar
     * @return the names of the entries
     * @throws IOException when the jar cannot be read
     */
    public static List<String> names(Path jar) throws IOException {
        List<String> names = new ArrayList<String>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (ZipEntry entry : entries(zip)) {
                names.add(entry.getName());
            }
        }
        return names;
    }

    /** The entries of a jar in the order of its central directory. */
    private static List<ZipEntry> entries(ZipFile zip) {
        List<ZipEntry> entries = new ArrayList<ZipEntry>();
        for (ZipEntry entry : Collections.list(zip.entries())) {
            entries.add(entry);
        }
        return entries;
    }

    private static byte[] content(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    /** The last modified time of an entry to the second: the extended timestamp field of a zip has no more. */
    private static long second(ZipEntry entry) {
        return entry.getLastModifiedTime().toInstant().getEpochSecond();
    }
}
