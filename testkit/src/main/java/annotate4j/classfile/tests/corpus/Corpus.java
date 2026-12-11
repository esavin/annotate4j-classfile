package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.ClassFileFixtures;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The class file corpus of plan task 4.2: every class file the tests of the corpus share,
 * grouped into named sources. A source is a set of class files with one origin:
 * <ul>
 * <li>an <b>artifact</b> — a test-scoped dependency of the project (plan task 4.1), read
 * as a zip of bytes, its classes never loaded;</li>
 * <li>a <b>fixture</b> — a committed directory of {@code testkit/src/main/resources/classfile},
 * packaged in the {@code annotate4j-classfile-testkit} jar (the 48.0 files and the preview
 * versions, decision D7);</li>
 * <li>a <b>compiled</b> set — sources compiled at run time with the system Java compiler
 * ({@code --release 8} … {@code --release 25}), with the {@code javac} of a JDK 17 for
 * 51.0 and with {@code --enable-preview} for 69.65535;</li>
 * <li>the <b>synthesized</b> files — structures no compiler writes, built byte by byte
 * ({@code CONSTANT_Dynamic_info}, {@code ModulePackages}, {@code ModuleMainClass}).</li>
 * </ul>
 * The corpus is built once per JVM and cached: the compilation of the sources takes a few
 * seconds and every test class of the package uses the same files.
 */
public final class Corpus {

    /** One class file of the corpus with its origin. */
    public record CorpusFile(String origin, String path, byte[] bytes) {
        public int minor() {
            return ClassFileFixtures.u2(bytes, ClassFileFixtures.VERSION_OFFSET);
        }

        public int major() {
            return ClassFileFixtures.u2(bytes, ClassFileFixtures.VERSION_OFFSET + 2);
        }

        /** The version of the file as the corpus names it: {@code "69.65535"}. */
        public String version() {
            return major() + "." + minor();
        }

        /** {@code origin:path (version)}, for the messages of the tests. */
        public String describe() {
            return origin + ": " + path + " (" + version() + ")";
        }
    }

    /** A named set of corpus files. */
    public interface Source {
        public String name();

        public List<CorpusFile> files() throws IOException;
    }

    /**
     * The test-scoped artifacts of plan task 4.1: the name of the source and a class file
     * inside the jar that identifies it on the class path. The marker is looked up as a
     * resource only to find the jar file; nothing is loaded from the jar.
     */
    private static final Map<String, String> ARTIFACTS = new LinkedHashMap<String, String>();

    static {
        ARTIFACTS.put("lucene-core-2.9.4", "org/apache/lucene/index/ByteSliceReader.class");
        ARTIFACTS.put("guava-r07", "com/google/common/base/CaseFormat.class");
        ARTIFACTS.put("jsr305-3.0.2", "javax/annotation/Nonnull.class");
        ARTIFACTS.put("commons-lang3-3.4", "org/apache/commons/lang3/StringUtils.class");
        ARTIFACTS.put("kotlin-stdlib-1.0.7", "kotlin/collections/ArraysKt___ArraysKt.class");
        ARTIFACTS.put("jackson-core-2.18.3", "com/fasterxml/jackson/core/JsonFactory.class");
        ARTIFACTS.put("snakeyaml-2.3", "org/yaml/snakeyaml/Yaml.class");
    }

    private static final List<Source> SOURCES = new ArrayList<Source>();
    private static List<CorpusFile> allFiles;

    static {
        // the corpus tests walk the files in parallel streams; the common pool defaults
        // to processors - 1 threads, and the walks are the heavy part of the suite
        if (System.getProperty("java.util.concurrent.ForkJoinPool.common.parallelism") == null) {
            System.setProperty("java.util.concurrent.ForkJoinPool.common.parallelism",
                    Integer.toString(Runtime.getRuntime().availableProcessors()));
        }
        for (Map.Entry<String, String> artifact : ARTIFACTS.entrySet()) {
            SOURCES.add(new ArtifactSource(artifact.getKey(), artifact.getValue()));
        }
        SOURCES.addAll(fixtureSources());
        SOURCES.addAll(CompiledSources.compiledSources());
        SOURCES.add(new SynthesizedFiles());
    }

    private Corpus() {
    }

    /** Every source of the corpus, in a fixed order. */
    public static List<Source> sources() {
        return SOURCES;
    }

    /**
     * The test-scoped artifacts of plan task 4.1 (plan task 1.3): the name of every artifact
     * and its jar, in the order of {@code ARTIFACTS}. A jar is located through a class
     * inside it that identifies it on the class path; nothing is loaded from a jar.
     *
     * @return the seven artifacts, by name
     * @throws IOException when an artifact is not a jar on the class path
     */
    public static Map<String, Path> artifacts() throws IOException {
        Map<String, Path> artifacts = new LinkedHashMap<String, Path>();
        for (Map.Entry<String, String> artifact : ARTIFACTS.entrySet()) {
            artifacts.put(artifact.getKey(), locateJar(artifact.getValue()));
        }
        return Collections.unmodifiableMap(artifacts);
    }

    /** The jar on the class path that holds the class file; nothing is loaded from it. */
    private static Path locateJar(String marker) throws IOException {
        URL resource = Corpus.class.getClassLoader().getResource(marker);
        if (resource == null || !"jar".equals(resource.getProtocol())) {
            throw new IOException("the corpus artifact of " + marker
                    + " is not a jar on the class path: " + resource);
        }
        try {
            return Paths.get(((JarURLConnection) resource.openConnection()).getJarFileURL().toURI());
        } catch (java.net.URISyntaxException e) {
            throw new IOException("the class path entry of " + marker + " is not a file: " + resource, e);
        }
    }

    /** Every class file of every source; each file appears once. */
    /**
     * Every file of the corpus, built once per JVM. The corpus tests run concurrently when
     * the surefire parallelism is on (several test classes call this from different TestNG
     * threads at once), so the lazy build is synchronized; the walk of the sources inside
     * the lock takes the monitors of the sources after the monitor of Corpus, and no source
     * build ever asks Corpus back, so the order can not cycle.
     */
    public static synchronized List<CorpusFile> files() throws IOException {
        if (allFiles == null) {
            List<CorpusFile> files = new ArrayList<CorpusFile>();
            for (Source source : SOURCES) {
                files.addAll(source.files());
            }
            allFiles = files;
        }
        return allFiles;
    }

    /**
     * The feature version of the running JDK: the {@code N} of {@code --release N} the
     * compiled sources use, capped at 25 — the newest release the corpus knows.
     */
    public static int release() {
        return Math.min(25, Runtime.version().feature());
    }

    /**
     * The home of a JDK 17 — the last release whose {@code javac} accepts
     * {@code --release 7} (class file version 51.0). Looked up in the system property
     * {@code jdk17.home}, the environment variable {@code JDK17_HOME},
     * {@code /usr/lib/jvm/java-17-openjdk-amd64} and any directory of
     * {@code /usr/lib/jvm} with "17" in its name and a {@code release} file, in this order.
     */
    public static Optional<Path> jdk17Home() {
        List<Path> candidates = new ArrayList<Path>();
        String property = System.getProperty("jdk17.home");
        if (property != null && !property.isBlank()) {
            candidates.add(Paths.get(property));
        }
        String environment = System.getenv("JDK17_HOME");
        if (environment != null && !environment.isBlank()) {
            candidates.add(Paths.get(environment));
        }
        candidates.add(Paths.get("/usr/lib/jvm/java-17-openjdk-amd64"));
        Path jvmDirectory = Paths.get("/usr/lib/jvm");
        if (Files.isDirectory(jvmDirectory)) {
            try (var stream = Files.list(jvmDirectory)) {
                for (Path candidate : stream.filter(p -> p.getFileName().toString().contains("17")).sorted().toList()) {
                    candidates.add(candidate);
                }
            } catch (IOException e) {
                // no JDK 17 then; the versions test reports 51.0 as skipped
            }
        }
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate.resolve("bin").resolve("javac"))
                    && Files.isRegularFile(candidate.resolve("release"))) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /** A test-scoped dependency read as a zip of class files. */
    private static final class ArtifactSource implements Source {
        private final String name;
        private final String marker;
        private List<CorpusFile> files;

        private ArtifactSource(String name, String marker) {
            this.name = name;
            this.marker = marker;
        }

        @Override
        public String name() {
            return "artifact " + name;
        }

        @Override
        public synchronized List<CorpusFile> files() throws IOException {
            if (files == null) {
                files = new ArrayList<CorpusFile>();
                Path jar = locateJar(marker);
                try (ZipFile zip = new ZipFile(jar.toFile())) {
                    List<String> names = new ArrayList<String>();
                    for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                        ZipEntry entry = entries.nextElement();
                        if (entry.getName().endsWith(".class")) {
                            names.add(entry.getName());
                        }
                    }
                    names.sort(null);
                    for (String entryName : names) {
                        try (InputStream in = zip.getInputStream(zip.getEntry(entryName))) {
                            files.add(new CorpusFile(name(), entryName, in.readAllBytes()));
                        }
                    }
                }
            }
            return files;
        }
    }

    /**
     * The committed directories of {@code testkit/src/main/resources/classfile}: walked on
     * disk when the class path holds a directory ({@code file:}, in the IDE or under
     * {@code target/classes}), and read from the archive when the class path holds the
     * testkit jar ({@code jar:}).
     */
    private static List<Source> fixtureSources() {
        URL root = Corpus.class.getClassLoader().getResource("classfile");
        if (root == null) {
            throw new IllegalStateException("the classfile fixtures are not on the class path: " + root);
        }
        try {
            if ("file".equals(root.getProtocol())) {
                List<Source> sources = new ArrayList<Source>();
                try (var stream = Files.list(Paths.get(root.toURI()))) {
                    for (Path directory : stream.filter(Files::isDirectory).sorted().toList()) {
                        sources.add(new FixtureSource(directory));
                    }
                }
                return sources;
            }
            if ("jar".equals(root.getProtocol())) {
                Path archive = Paths.get(((JarURLConnection) root.openConnection()).getJarFileURL().toURI());
                Map<String, List<String>> entriesByDirectory = new TreeMap<String, List<String>>();
                try (ZipFile zip = new ZipFile(archive.toFile())) {
                    for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                        String entryName = entries.nextElement().getName();
                        if (!entryName.startsWith("classfile/") || !entryName.endsWith(".class")) {
                            continue;
                        }
                        String relative = entryName.substring("classfile/".length());
                        int slash = relative.indexOf('/');
                        if (slash > 0 && slash + 1 < relative.length()) {
                            entriesByDirectory.computeIfAbsent(relative.substring(0, slash),
                                    key -> new ArrayList<String>()).add(entryName);
                        }
                    }
                }
                List<Source> sources = new ArrayList<Source>();
                for (Map.Entry<String, List<String>> group : entriesByDirectory.entrySet()) {
                    List<String> entryNames = group.getValue();
                    Collections.sort(entryNames);
                    sources.add(new FixtureSource(archive, group.getKey(), entryNames));
                }
                return sources;
            }
            throw new IllegalStateException("the classfile fixtures are not on the class path: " + root);
        } catch (IOException | java.net.URISyntaxException e) {
            throw new IllegalStateException("the classfile fixtures can not be listed: " + root, e);
        }
    }

    private static final class FixtureSource implements Source {
        private final String directoryName;
        private final Path directory;
        private final Path archive;
        private final List<String> entryNames;
        private List<CorpusFile> files;

        private FixtureSource(Path directory) {
            this.directoryName = directory.getFileName().toString();
            this.directory = directory;
            this.archive = null;
            this.entryNames = List.of();
        }

        private FixtureSource(Path archive, String directoryName, List<String> entryNames) {
            this.directoryName = directoryName;
            this.directory = null;
            this.archive = archive;
            this.entryNames = entryNames;
        }

        @Override
        public String name() {
            return "fixtures " + directoryName;
        }

        @Override
        public synchronized List<CorpusFile> files() throws IOException {
            if (files == null) {
                files = directory != null ? readDirectory() : readArchive();
            }
            return files;
        }

        private List<CorpusFile> readDirectory() throws IOException {
            List<CorpusFile> read = new ArrayList<CorpusFile>();
            List<Path> classFiles;
            try (var stream = Files.walk(directory)) {
                classFiles = stream.filter(p -> p.toString().endsWith(".class")).sorted().toList();
            }
            for (Path classFile : classFiles) {
                read.add(new CorpusFile(name(), directory.relativize(classFile).toString(),
                        Files.readAllBytes(classFile)));
            }
            return read;
        }

        private List<CorpusFile> readArchive() throws IOException {
            List<CorpusFile> read = new ArrayList<CorpusFile>();
            String prefix = "classfile/" + directoryName + "/";
            try (ZipFile zip = new ZipFile(archive.toFile())) {
                for (String entryName : entryNames) {
                    ZipEntry entry = zip.getEntry(entryName);
                    try (InputStream in = zip.getInputStream(entry)) {
                        read.add(new CorpusFile(name(), entryName.substring(prefix.length()), in.readAllBytes()));
                    }
                }
            }
            return read;
        }
    }
}
