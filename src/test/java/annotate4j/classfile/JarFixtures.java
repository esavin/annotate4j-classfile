package annotate4j.classfile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Jars for the tests of the class space and the jar writer (plan task 1.3). A jar is
 * described entry by entry — the order of the entries, directory entries, the compression
 * method, the time, the comment, the extra field — and built with {@link ZipOutputStream};
 * a manifest is given as its raw text; the class files of a directory compiled by
 * {@link ClassFileFixtures} become the entries of the jar. A multi-release layout is
 * assembled from class files compiled from <b>different sources per version</b>, never
 * from a copy of one file with its version replaced ({@code ClassFileFixtures.withVersion}):
 * a versioned entry declares what that version of the class declares.
 * <pre>
 * Path jar = JarFixtures.jar()
 *         .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")))
 *         .add(JarFixtures.directory("META-INF/"))
 *         .add(JarFixtures.file("pkg/Alpha.class", alpha).stored().comment("the class"))
 *         .addAll(JarFixtures.classFiles(classes))
 *         .archiveComment("why not")
 *         .writeTo(Files.createTempDirectory("fixtures"));
 * </pre>
 * An entry without a time gets {@link #DEFAULT_TIME}, so that two jars built from one
 * description are equal. The extended timestamp field of the entries is written by the
 * JDK itself from the time; an extra field given to an entry must not use its id
 * ({@code 0x5455}), {@link #unixExtra(int, int)} and {@link #customExtra(int, byte[])}
 * build the others.
 *
 * @author Eugene Savin
 */
public final class JarFixtures {

    /** The time of an entry that says none: a whole second, so that the DOS time of the zip keeps it exactly. */
    public static final FileTime DEFAULT_TIME = FileTime.from(Instant.parse("2024-05-06T07:08:10Z"));

    /** The Info-Zip Unix field (extra field id {@code 0x7875}) of a jar made on Unix: the version, the uid and the gid. */
    private static final int UNIX_EXTRA_ID = 0x7875;

    private JarFixtures() {
    }

    /**
     * A file entry, deflated by default, with {@link #DEFAULT_TIME} unless it says another time.
     *
     * @param path    the name of the zip entry, {@code /}-separated
     * @param content the content of the entry
     * @return the entry, to give it a method, a time, a comment or an extra field
     */
    public static Entry file(String path, byte[] content) {
        return new Entry(path, content.clone(), false);
    }

    /**
     * A directory entry — a name that ends with {@code /} and holds no bytes — stored by default,
     * the way most archivers write it; {@link Entry#deflated()} gives the way the jars of
     * snakeyaml and jackson-core are written.
     *
     * @param path the name of the zip entry, ending with {@code /}
     * @return the entry, to give it a method or a time
     */
    public static Entry directory(String path) {
        return new Entry(path, new byte[0], true).stored();
    }

    /** An empty jar, to add entries to. */
    public static Jar jar() {
        return new Jar();
    }

    /**
     * A manifest as the jar tool writes it: every argument is one {@code Name: value} line,
     * short enough not to be folded, and the empty line ends the main section.
     *
     * @param attributes the attributes of the main section, for example {@code "Multi-Release: true"}
     * @return the bytes of the manifest
     */
    public static byte[] manifest(String... attributes) {
        StringBuilder text = new StringBuilder("Manifest-Version: 1.0\r\n");
        for (String attribute : attributes) {
            if (!attribute.matches("[\\x20-\\x7e&&[^:]]+: [^\\r\\n]*") || attribute.length() > 70) {
                throw new IllegalArgumentException("an attribute is a short \"Name: value\" line: " + attribute);
            }
            text.append(attribute).append("\r\n");
        }
        return text.append("\r\n").toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * The Info-Zip Unix field of an entry: the version 1 of the field, the uid and the gid
     * of the file. An extra field a real jar carries and the jar writer does not promise to
     * keep.
     *
     * @param uid the user id
     * @param gid the group id
     * @return the bytes of the extra field
     */
    public static byte[] unixExtra(int uid, int gid) {
        return customExtra(UNIX_EXTRA_ID, new byte[]{1,
                (byte) uid, (byte) (uid >> 8), (byte) (uid >> 16), (byte) (uid >> 24),
                (byte) gid, (byte) (gid >> 8), (byte) (gid >> 16), (byte) (gid >> 24)});
    }

    /**
     * An extra field of an entry: the header id, the size of the data and the data. The
     * field is written as it is given, in the local header and in the central directory.
     *
     * @param id   the header id of the field, neither {@code 0x0001} (ZIP64) nor {@code 0x5455} (the timestamps the JDK writes)
     * @param data the data of the field, at most 65 535 bytes
     * @return the bytes of the extra field
     */
    public static byte[] customExtra(int id, byte[] data) {
        if (id == 0x0001 || id == 0x5455 || id < 0 || id > 0xFFFF || data.length > 0xFFFF) {
            throw new IllegalArgumentException("the id of an extra field of a fixture: " + Integer.toHexString(id));
        }
        byte[] field = new byte[4 + data.length];
        field[0] = (byte) id;
        field[1] = (byte) (id >> 8);
        field[2] = (byte) data.length;
        field[3] = (byte) (data.length >> 8);
        System.arraycopy(data, 0, field, 4, data.length);
        return field;
    }

    /**
     * Every class file under a directory, in the order of their relative paths: what a
     * directory of classes compiled by {@link ClassFileFixtures#compileDirectory} holds.
     *
     * @param classes the directory with the class files
     * @return the file entries of the class files, deflated by default
     * @throws IOException when a file cannot be read
     */
    public static List<Entry> classFiles(Path classes) throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(classes)) {
            files = walk.filter(file -> file.toString().endsWith(".class"))
                    .map(classes::relativize).sorted().toList();
        }
        List<Entry> entries = new ArrayList<Entry>();
        for (Path relative : files) {
            String path = relative.toString().replace('\\', '/');
            entries.add(file(path, Files.readAllBytes(classes.resolve(relative))));
        }
        return entries;
    }

    /**
     * A zip with one name twice — what {@link ZipOutputStream} refuses to write and a
     * class space must refuse to read: two entries under one path cannot be written back
     * one by one. Both entries are stored uncompressed, with no time and no extra field.
     *
     * @param path   the name of both entries
     * @param first  the content of the first entry
     * @param second the content of the second entry
     * @return the bytes of the zip
     * @throws IOException never; the output is a buffer
     */
    public static byte[] zipWithOneNameTwice(String path, byte[] first, byte[] second) throws IOException {
        byte[] name = path.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<Integer>();
        for (byte[] content : new byte[][]{first, second}) {
            offsets.add(out.size());
            CRC32 crc = new CRC32();
            crc.update(content);
            little(out, 0x04034b50);                     // local file header
            little16(out, 20);                           // version needed
            little16(out, 0);                            // flags
            little16(out, ZipEntry.STORED);
            little16(out, 0);                            // time
            little16(out, 0x21);                         // date: 1980-01-01
            little(out, crc.getValue());
            little(out, content.length);
            little(out, content.length);
            little16(out, name.length);
            little16(out, 0);                            // extra
            out.write(name);
            out.write(content);
        }
        int central = out.size();
        for (int i = 0; i < offsets.size(); i++) {
            byte[] content = i == 0 ? first : second;
            CRC32 crc = new CRC32();
            crc.update(content);
            little(out, 0x02014b50);                     // central directory header
            little16(out, 20);                           // version made by
            little16(out, 20);                           // version needed
            little16(out, 0);
            little16(out, ZipEntry.STORED);
            little16(out, 0);
            little16(out, 0x21);
            little(out, crc.getValue());                 // what a reader takes from the central directory
            little(out, content.length);
            little(out, content.length);
            little16(out, name.length);
            little16(out, 0);                            // extra
            little16(out, 0);                            // comment
            little16(out, 0);                            // disk
            little16(out, 0);                            // internal attributes
            little(out, 0);                              // external attributes
            little(out, (long) offsets.get(i).intValue());
            out.write(name);
        }
        int size = out.size() - central;
        little(out, 0x06054b50);                         // end of central directory
        little16(out, 0);
        little16(out, 0);
        little16(out, 2);
        little16(out, 2);
        little(out, size);
        little(out, central);
        little16(out, 0);
        return out.toByteArray();
    }

    private static void little(ByteArrayOutputStream out, long value) throws IOException {
        for (int i = 0; i < 4; i++) {
            out.write((int) (value >> (8 * i)) & 0xFF);
        }
    }

    private static void little16(ByteArrayOutputStream out, int value) throws IOException {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }

    /** The alias of the key pair of the fixtures, and the password of its keystore: made up, for the tests only. */
    private static final String ALIAS = "fixture";
    private static final String PASSWORD = "fixture-password";

    /** The keystore with the key pair of the fixtures, made by keytool the first time a test signs a jar. */
    private static Path keystore;

    /**
     * Signs the jar in place with {@code jarsigner}, with a self-signed certificate that
     * {@code keytool} makes the first time a test asks for it. The two tools are run from
     * the {@code bin} of the running JDK; a runtime without them signs nothing.
     *
     * @param jar the jar to sign; the signed jar replaces it
     * @return whether the jar was signed
     * @throws IOException when a tool cannot be run or fails
     */
    public static synchronized boolean sign(Path jar) throws IOException {
        Path keytool = tool("keytool");
        Path jarsigner = tool("jarsigner");
        if (keytool == null || jarsigner == null) {
            return false;
        }
        if (keystore == null) {
            keystore = Files.createTempDirectory("jarfixtures-keystore").resolve("keystore.p12");
            run(keytool, "-genkeypair", "-keystore", keystore.toString(), "-storetype", "PKCS12",
                    "-storepass", PASSWORD, "-keypass", PASSWORD, "-alias", ALIAS, "-keyalg", "RSA",
                    "-keysize", "2048", "-validity", "2", "-dname", "CN=JarFixtures, O=annotate4j, C=XX");
        }
        run(jarsigner, "-keystore", keystore.toString(), "-storepass", PASSWORD, "-keypass", PASSWORD,
                jar.toString(), ALIAS);
        return true;
    }

    /**
     * What {@code jarsigner -verify} says about a jar: the real verification of the
     * signature, not the presence of the signature files — {@code jar verified.} for a
     * signed jar whose content is as it was signed, {@code jar is unsigned.} for a jar
     * without a signature, a digest error for a changed entry.
     *
     * @param jar the jar to verify
     * @return what the tool printed, with its exit code when it is not 0; {@code null}
     *         when the running JDK has no {@code jarsigner}
     * @throws IOException when the tool cannot be run
     */
    public static String verification(Path jar) throws IOException {
        Path jarsigner = tool("jarsigner");
        if (jarsigner == null) {
            return null;
        }
        return run(jarsigner, "-verify", jar.toString());
    }

    /** A tool of the {@code bin} of the running JDK, or {@code null} when it is not there. */
    private static Path tool(String name) {
        Path binary = Path.of(System.getProperty("java.home"), "bin", name);
        return Files.isRegularFile(binary) && Files.isExecutable(binary) ? binary : null;
    }

    /** Runs a tool and returns what it printed; a tool that fails is an exception with its output. */
    private static String run(Path tool, String... arguments) throws IOException {
        List<String> command = new ArrayList<String>();
        command.add(tool.toString());
        command.addAll(List.of(arguments));
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output;
            try (InputStream in = process.getInputStream()) {
                output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            int exit = process.waitFor();
            if (exit != 0) {
                throw new IOException(tool.getFileName() + " exited with " + exit + ": " + output);
            }
            return output;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(tool.getFileName() + " was interrupted", e);
        }
    }

    /**
     * The class files of a directory as the versioned entries of a multi-release layout:
     * every file under {@code META-INF/versions/<version>/}, in the order of
     * {@link #classFiles}. Compile the directory from the sources of that release — a
     * versioned entry declares what that version of the class declares; a copy of another
     * class file with its version replaced is not a versioned entry.
     *
     * @param classes the directory with the class files compiled for the release
     * @param version the multi-release version they are the files of, 9 or above
     * @return the file entries under the directory of the version
     * @throws IOException when a file cannot be read
     */
    public static List<Entry> versionedClassFiles(Path classes, int version) throws IOException {
        if (version < 9) {
            throw new IllegalArgumentException("a versioned entry names a version of 9 or above, not " + version);
        }
        List<Entry> versioned = new ArrayList<Entry>();
        for (Entry entry : classFiles(classes)) {
            versioned.add(file("META-INF/versions/" + version + "/" + entry.path, entry.content));
        }
        return versioned;
    }

    /**
     * One entry of a jar to build.
     */
    public static final class Entry {

        private final String path;
        private final byte[] content;
        private final boolean directory;
        private int method = ZipEntry.DEFLATED;
        private FileTime time = DEFAULT_TIME;
        private String comment;
        private byte[] extra;

        private Entry(String path, byte[] content, boolean directory) {
            this.path = path;
            this.content = content;
            this.directory = directory;
        }

        /** Compresses the entry with {@link ZipEntry#STORED}. */
        public Entry stored() {
            method = ZipEntry.STORED;
            return this;
        }

        /** Compresses the entry with {@link ZipEntry#DEFLATED}; this is the default. */
        public Entry deflated() {
            method = ZipEntry.DEFLATED;
            return this;
        }

        /**
         * @param time the last modified time of the entry; {@link #DEFAULT_TIME} unless set
         * @return this entry
         */
        public Entry time(FileTime time) {
            this.time = time;
            return this;
        }

        /**
         * @param comment the comment of the zip entry
         * @return this entry
         */
        public Entry comment(String comment) {
            this.comment = comment;
            return this;
        }

        /**
         * @param extra the extra field of the entry, from {@link JarFixtures#unixExtra(int, int)} or {@link JarFixtures#customExtra(int, byte[])}
         * @return this entry
         */
        public Entry extra(byte[] extra) {
            this.extra = extra;
            return this;
        }
    }

    /**
     * A jar under construction: the entries in the order they are added, and an archive
     * comment if one is given.
     */
    public static final class Jar {

        private final List<Entry> entries = new ArrayList<Entry>();
        private String archiveComment;

        private Jar() {
        }

        /**
         * @param entry an entry to add at the end
         * @return this jar
         */
        public Jar add(Entry entry) {
            entries.add(entry);
            return this;
        }

        /**
         * @param more the entries to add at the end, in their order
         * @return this jar
         */
        public Jar addAll(List<Entry> more) {
            entries.addAll(more);
            return this;
        }

        /**
         * @param comment the comment of the archive; {@code null} for none
         * @return this jar
         */
        public Jar archiveComment(String comment) {
            this.archiveComment = comment;
            return this;
        }

        /**
         * The entries of the jar in the order they will be written.
         *
         * @return the paths of the entries
         */
        public List<String> paths() {
            List<String> paths = new ArrayList<String>();
            for (Entry entry : entries) {
                paths.add(entry.path);
            }
            return paths;
        }

        /**
         * @return the bytes of the jar
         * @throws IOException when the jar cannot be built
         */
        public byte[] bytes() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
                if (archiveComment != null) {
                    zip.setComment(archiveComment);
                }
                for (Entry entry : entries) {
                    zip.putNextEntry(zipEntry(entry));
                    if (!entry.directory) {
                        zip.write(entry.content);
                    }
                    zip.closeEntry();
                }
            }
            return out.toByteArray();
        }

        /**
         * Writes the jar to a file, creating the directories it needs.
         *
         * @param file the file to write
         * @return the file
         * @throws IOException when the file cannot be written
         */
        public Path write(Path file) throws IOException {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.write(file, bytes());
            return file;
        }

        /**
         * Writes the jar into a directory under a name of its own.
         *
         * @param directory an existing directory
         * @return the file
         * @throws IOException when the file cannot be written
         */
        public Path writeTo(Path directory) throws IOException {
            Path file = Files.createTempFile(directory, "jar-", ".jar");
            return write(file);
        }

        private static ZipEntry zipEntry(Entry entry) {
            ZipEntry zipEntry = new ZipEntry(entry.path);
            zipEntry.setMethod(entry.method == ZipEntry.STORED ? ZipEntry.STORED : ZipEntry.DEFLATED);
            zipEntry.setLastModifiedTime(entry.time);
            if (entry.method == ZipEntry.STORED) {
                CRC32 crc = new CRC32();
                crc.update(entry.content);
                zipEntry.setSize(entry.content.length);
                zipEntry.setCompressedSize(entry.content.length);
                zipEntry.setCrc(crc.getValue());
            }
            if (entry.comment != null) {
                zipEntry.setComment(entry.comment);
            }
            if (entry.extra != null) {
                zipEntry.setExtra(entry.extra);
            }
            return zipEntry;
        }
    }
}
