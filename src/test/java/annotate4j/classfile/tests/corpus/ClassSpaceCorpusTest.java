package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The class space of plan task 1.1 on the artifacts of the corpus: the two multi-release
 * jars give one node per class and one node per module descriptor — named by the module,
 * with an empty base file — and lucene-core, a plain jar, gives exactly one node per class
 * file. The declarations of a class may differ between its files: in jackson-core the field
 * {@code x} of {@code BigSignificand} is an {@code int[]} in the base file and a
 * {@code byte[]} in the file of the version 11. The loads run in parallel: every artifact
 * has a space of its own. Every method depends on the focused tests of the space, so that
 * a defect shows there first and not after minutes of loads (plan task 1.3); when the class
 * runs alone, the dependency is ignored and the methods run. The dependency is declared on
 * the methods, not on the class: TestNG 7.9 honours {@code ignoreMissingDependencies} on a
 * method only.
 *
 * @author Eugene Savin
 */
public class ClassSpaceCorpusTest {

    /** What an artifact must give: its classes, its module descriptor, its class files, its entries. */
    private record Artifact(String name, String marker, int classes, String module, int classFiles, int entries) {
    }

    private static final String FDP = "com/fasterxml/jackson/core/internal/shaded/fdp/v2_18_3/";

    private static final List<Artifact> ARTIFACTS = List.of(
            new Artifact("jackson-core-2.18.3", "com/fasterxml/jackson/core/JsonFactory.class",
                    211, "com.fasterxml.jackson.core", 221, 293),
            new Artifact("snakeyaml-2.3", "org/yaml/snakeyaml/Yaml.class",
                    235, "org.yaml.snakeyaml", 238, 284),
            new Artifact("lucene-core-2.9.4", "org/apache/lucene/index/ByteSliceReader.class",
                    747, null, 747, 768));

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testTheArtifactsLoadWithTheirNodesAndTheirEntries() throws Exception {
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            // the loads run in parallel: every artifact has a space of its own
            ARTIFACTS.parallelStream().forEach(artifact -> {
                try {
                    failures.addAll(check(artifact));
                } catch (Exception e) {
                    failures.add(artifact.name() + ": the load threw " + e);
                }
            });
        }
        Collections.sort(failures);
        Assert.assertTrue(failures.isEmpty(), "the artifacts of the corpus must load with their nodes and entries:\n"
                + String.join("\n", failures));
        System.out.println("[corpus] the class space loaded " + ARTIFACTS.stream().mapToInt(a -> a.classFiles()).sum()
                + " class files of " + ARTIFACTS.size() + " artifacts");
    }

    private static List<String> check(Artifact artifact) throws Exception {
        ClassSpace space = ClassSpace.load(jarOf(artifact.marker()));
        List<String> failures = new ArrayList<String>();
        int classes = 0;
        int modules = 0;
        int classFiles = 0;
        for (ClassNode node : space.classes()) {
            if (node.isModule()) {
                modules++;
            } else {
                classes++;
            }
            classFiles += node.files().size();
        }
        if (classes != artifact.classes()) {
            failures.add(artifact.name() + ": " + classes + " classes, expected " + artifact.classes());
        }
        if (classFiles != artifact.classFiles()) {
            failures.add(artifact.name() + ": " + classFiles + " class files, expected " + artifact.classFiles());
        }
        if (space.entries().size() != artifact.entries()) {
            failures.add(artifact.name() + ": " + space.entries().size() + " entries, expected " + artifact.entries());
        }
        if (artifact.module() == null) {
            if (modules != 0) {
                failures.add(artifact.name() + ": " + modules + " module descriptors, expected none");
            }
            if (space.classes().size() != artifact.classFiles()) {
                failures.add(artifact.name() + ": the number of nodes must equal the number of class files, "
                        + space.classes().size() + " and " + artifact.classFiles());
            }
        } else {
            // the descriptor is named by the module; it exists only as a versioned file and has no base file
            ClassNode descriptor = space.node(artifact.module());
            String how = "the module descriptor of " + artifact.name();
            if (descriptor == null || !descriptor.isModule()) {
                failures.add(how + " is not the node " + artifact.module());
            } else {
                List<ClassFileEntry> files = descriptor.files();
                if (!descriptor.base().isEmpty()) {
                    failures.add(how + " has a base file, expected none");
                }
                if (files.size() != 1 || files.get(0).version() != 9) {
                    failures.add(how + " has the files " + files + ", expected one file of version 9");
                } else if (!files.get(0).outputPath().equals("META-INF/versions/9/module-info.class")) {
                    failures.add(how + " would be written under " + files.get(0).outputPath());
                }
            }
            if (space.node("module-info") != null) {
                failures.add(artifact.name() + ": module-info is a node, the descriptors must be named by their modules");
            }
            if (modules != 1) {
                failures.add(artifact.name() + ": " + modules + " module descriptors, expected 1");
            }
        }
        return failures;
    }

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testTheFilesOfAMultiReleaseClassKeepTheDeclarationsOfTheirVersions() throws Exception {
        ClassSpace space;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            space = ClassSpace.load(jarOf("com/fasterxml/jackson/core/JsonFactory.class"));
        }
        ClassNode integerMath = space.node(FDP + "FastIntegerMath");
        Assert.assertNotNull(integerMath);
        Assert.assertEquals(versions(integerMath), List.of(0, 11, 17, 21, 22), "a file per version of the jar");
        ClassNode significand = space.node(FDP + "BigSignificand");
        Assert.assertNotNull(significand);
        Assert.assertEquals(versions(significand), List.of(0, 11));
        // the base file and the file of the version 11 are different class files with different declarations
        Assert.assertEquals(fieldDescriptor(significand.base().orElseThrow(), "x"), "[I");
        Assert.assertEquals(fieldDescriptor(significand.files().get(1), "x"), "[B");
        Assert.assertEquals(significand.base().orElseThrow().classFile().getMajorVersion(), (short) 52);
        Assert.assertEquals(significand.files().get(1).classFile().getMajorVersion(), (short) 55);
    }

    private static List<Integer> versions(ClassNode node) {
        List<Integer> versions = new ArrayList<Integer>();
        for (ClassFileEntry file : node.files()) {
            versions.add(file.version());
        }
        return versions;
    }

    /** The descriptor of a field of a class file as its {@code CONSTANT_Utf8_info} spells it. */
    private static String fieldDescriptor(ClassFileEntry entry, String field) {
        for (Field declared : entry.classFile().getFieldList()) {
            String name = ((Utf8Info) entry.classFile().getConstantPoolList().get((declared.getNameIndex() & 0xFFFF) - 1)).getBytesStr();
            if (name.equals(field)) {
                return ((Utf8Info) entry.classFile().getConstantPoolList().get((declared.getDescriptorIndex() & 0xFFFF) - 1)).getBytesStr();
            }
        }
        throw new AssertionError("no field " + field + " in " + entry.location());
    }

    /**
     * The jar an artifact of the corpus is: a class file inside it identifies it on the
     * class path. The lookup of {@code Corpus.ArtifactSource.locateJar}; the
     * {@code Corpus.artifacts()} of plan task 1.3 will replace it.
     */
    private static Path jarOf(String marker) throws Exception {
        URL resource = Corpus.class.getClassLoader().getResource(marker);
        if (resource == null || !"jar".equals(resource.getProtocol())) {
            throw new IllegalStateException("the corpus artifact of " + marker + " is not a jar on the class path: " + resource);
        }
        return Paths.get(((JarURLConnection) resource.openConnection()).getJarFileURL().toURI());
    }
}
