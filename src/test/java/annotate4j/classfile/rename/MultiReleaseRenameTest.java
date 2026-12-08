package annotate4j.classfile.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.space.ClassSpace;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The multi-release files of a jar after a renaming, checked by a class loader that reads
 * the versioned entry of one runtime (plan task 5.7, item (g) of the stage file): one
 * {@code URLClassLoader} runs the files of its own runtime only, so it covers one version
 * of every class; the loader of this test takes, for a runtime {@code N}, the newest file
 * of a class not above {@code N} — the base file, or the file under
 * {@code META-INF/versions/N/} — and every class is loaded for the runtimes 8, 9, 11,
 * 16, 17 and 21, before and after every class is renamed. The fixture is the layout of
 * plan task 3.4: {@code A} has a base file and one of version 9, {@code B} a base file
 * and the files of 11 and 17, {@code C} a base file only, {@code E} changes its
 * superclass in the file of 17 — a base caller with a versioned callee, and {@code A/9}
 * with {@code B/17}.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class MultiReleaseRenameTest {

    /** What every class says for a runtime: {@code which()} of A, B, C and E, and {@code callB()} of A and C. */
    private static final Map<Integer, List<String>> EXPECTED = new LinkedHashMap<Integer, List<String>>();

    static {
        EXPECTED.put(8, List.of("A base", "B base", "C base", "A base", "B base", "B base"));
        EXPECTED.put(9, List.of("A/9", "B base", "C base", "A/9", "B base", "B base"));
        EXPECTED.put(11, List.of("A/9", "B/11", "C base", "A/9", "B/11", "B/11"));
        EXPECTED.put(16, List.of("A/9", "B/11", "C base", "A/9", "B/11", "B/11"));
        EXPECTED.put(17, List.of("A/9", "B/17", "C base", "B/17", "B/17", "B/17"));
        EXPECTED.put(21, List.of("A/9", "B/17", "C base", "B/17", "B/17", "B/17"));
    }

    private static final List<String> CLASSES = List.of("a/A", "b/B", "c/C", "e/E");

    static byte[] multiReleaseJar() throws Exception {
        Path base = ClassFileFixtures.compileDirectory(java.util.Map.of(
                "a/A.java", """
                        package a;

                        public class A {
                            public String which() {
                                return "A base";
                            }

                            public String callB() {
                                return new b.B().which();
                            }
                        }
                        """,
                        "b/B.java", """
                        package b;

                        public class B {
                            public String which() {
                                return "B base";
                            }
                        }
                        """,
                        "c/C.java", """
                        package c;

                        public class C {
                            public String which() {
                                return "C base";
                            }

                            public String callB() {
                                return new b.B().which();
                            }
                        }
                        """,
                        "e/E.java", """
                        package e;

                        public class E extends a.A {
                        }
                        """), "--release", "8");
        Path nine = ClassFileFixtures.compileDirectory(java.util.Map.of(
                "a/A.java", """
                        package a;

                        public class A {
                            public String which() {
                                return "A/9";
                            }

                            public String callB() {
                                return new b.B().which();
                            }
                        }
                        """), "--release", "9", "-cp", base.toString());     // b.B comes from the base classes
        Path eleven = ClassFileFixtures.compileDirectory(java.util.Map.of(
                "b/B.java", """
                        package b;

                        public class B {
                            public String which() {
                                return "B/11";
                            }
                        }
                        """), "--release", "11");
        Path seventeen = ClassFileFixtures.compileDirectory(java.util.Map.of(
                "b/B.java", """
                        package b;

                        public class B {
                            public String which() {
                                return "B/17";
                            }
                        }
                        """,
                        "e/E.java", """
                        package e;

                        public class E extends b.B {
                        }
                        """), "--release", "17");
        return JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Multi-Release: true")))
                .addAll(JarFixtures.classFiles(base))
                .addAll(JarFixtures.versionedClassFiles(nine, 9))
                .addAll(JarFixtures.versionedClassFiles(eleven, 11))
                .addAll(JarFixtures.versionedClassFiles(seventeen, 17))
                .bytes();
    }

    @Test
    public void testEveryRuntimeReadsTheSameVersionOfEveryClassBeforeAndAfterTheRenaming() throws Exception {
        byte[] bytes = multiReleaseJar();
        Path jar = Files.write(Files.createTempDirectory("rename-mr").resolve("mr.jar"), bytes);
        ClassSpace space = RenameFixtures.load(jar);
        Assert.assertEquals(space.node("a/A").files().size(), 2, "the base file and the file of version 9");
        Assert.assertEquals(space.node("b/B").files().size(), 3);
        Assert.assertEquals(space.node("c/C").files().size(), 1);
        Assert.assertEquals(space.node("e/E").files().size(), 2);
        Assert.assertEquals(space.linker().views().size(), 4, "the base view and the views of 9, 11 and 17");

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        for (String name : CLASSES) {
            renamer.renameClass(name, "renamed/" + name);
        }
        RenameReport report = renamer.apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Path out = Files.createTempDirectory("rename-mr").resolve("renamed.jar");
        space.write(out);
        byte[] renamed = Files.readAllBytes(out);

        Map<String, byte[]> originalFiles = entries(bytes);
        Map<String, byte[]> renamedFiles = entries(renamed);
        for (Map.Entry<Integer, List<String>> expected : EXPECTED.entrySet()) {
            int runtime = expected.getKey();
            VersionedLoader original = new VersionedLoader(originalFiles, runtime);
            VersionedLoader moved = new VersionedLoader(renamedFiles, runtime);
            List<String> said = new java.util.ArrayList<String>();
            List<String> saidAfter = new java.util.ArrayList<String>();
            for (String name : List.of("a/A", "b/B", "c/C", "e/E")) {
                said.add(say(original, name, "which"));
                saidAfter.add(say(moved, "renamed/" + name, "which"));
            }
            for (String name : List.of("a/A", "c/C")) {
                said.add(say(original, name, "callB"));
                saidAfter.add(say(moved, "renamed/" + name, "callB"));
            }
            Assert.assertEquals(said, expected.getValue(), "the original jar at runtime " + runtime);
            Assert.assertEquals(saidAfter, expected.getValue(), "the renamed jar at runtime " + runtime);
        }
    }

    private static String say(VersionedLoader loader, String name, String method) throws Exception {
        Class<?> type = Class.forName(name.replace('/', '.'), true, loader);
        return String.valueOf(type.getDeclaredConstructor().newInstance().getClass().getMethod(method).invoke(
                type.getDeclaredConstructor().newInstance()));
    }

    /** The entries of a jar by their path. */
    private static Map<String, byte[]> entries(byte[] jar) throws IOException {
        Path file = Files.write(Files.createTempDirectory("rename-mr").resolve("entries.jar"), jar);
        Map<String, byte[]> entries = new HashMap<String, byte[]>();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            for (ZipEntry entry : zip.stream().toList()) {
                if (!entry.isDirectory()) {
                    entries.put(entry.getName(), zip.getInputStream(entry).readAllBytes());
                }
            }
        }
        return entries;
    }

    /**
     * A class loader over the entries of a multi-release jar for one runtime: the newest
     * file of a class not above the runtime, the base file counting as the version 0.
     * The platform is the parent; the loader defines every class of the jar itself.
     */
    static final class VersionedLoader extends ClassLoader {

        private final Map<String, byte[]> entries;
        private final int runtime;

        VersionedLoader(Map<String, byte[]> entries, int runtime) {
            super(ClassLoader.getPlatformClassLoader());
            this.entries = entries;
            this.runtime = runtime;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            String path = name.replace('.', '/') + ".class";
            for (int version = runtime; version >= 9; version--) {
                byte[] bytes = entries.get("META-INF/versions/" + version + "/" + path);
                if (bytes != null) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
            }
            byte[] base = entries.get(path);
            if (base == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, base, 0, base.length);
        }
    }
}
