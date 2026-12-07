package annotate4j.classfile.space;

import annotate4j.classfile.JarComparison;
import annotate4j.classfile.JarFixtures;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The jar writer of plan task 1.2 on signatures (decision D9): a signed jar that was not
 * changed — no class file changed, none added by hand — keeps its signature files, and the
 * signature still verifies: the verification of {@code jarsigner}, not only the equality of
 * the {@code .SF} and {@code .RSA} entries. When a class file changed or was added by hand,
 * the entries of the signature are not carried over — the signature files of
 * {@code META-INF} and its {@code SIG-*} files, the extension case-insensitive — and the
 * report says so with {@code W-SIGNATURES-REMOVED} for each; the manifest with its digests
 * is not rewritten, and the jar is unsigned.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class JarWriterSignatureTest {

    /** What {@code jarsigner} adds to the jar: the signature file and the signature block, named after the alias. */
    private static final List<String> SIGNATURE_FILES = List.of("META-INF/FIXTURE.SF", "META-INF/FIXTURE.RSA");

    private static ClassSpace load(Path source) throws Exception {
        try (annotate4j.classfile.tests.corpus.LoaderWarnings ignored = annotate4j.classfile.tests.corpus.LoaderWarnings.silence()) {
            return ClassSpace.load(source);
        }
    }

    /** A jar with two classes, a manifest and a service file, signed with the key pair of the fixtures. */
    private static Path signedJar(String name) throws Exception {
        Path classes = ClassSpaceTest.compiledClasses();
        Path directory = Files.createTempDirectory(name);
        Path jar = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")))
                .add(JarFixtures.file("pkg/Alpha.class", Files.readAllBytes(classes.resolve("pkg/Alpha.class"))))
                .add(JarFixtures.file("pkg/Beta.class", Files.readAllBytes(classes.resolve("pkg/Beta.class"))))
                .add(JarFixtures.file("META-INF/services/pkg.Service", "pkg.Beta".getBytes(StandardCharsets.UTF_8)))
                .write(directory.resolve("signed.jar"));
        if (!JarFixtures.sign(jar)) {
            throw new SkipException("the JDK has no keytool and jarsigner: a signed jar cannot be made");
        }
        return jar;
    }

    @Test
    public void testASignedJarThatWasNotChangedStillVerifies() throws Exception {
        Path signed = signedJar("jarwriter-signed");
        Assert.assertTrue(JarFixtures.verification(signed).contains("jar verified."), "the fixture is signed and verifies");
        Assert.assertTrue(JarComparison.names(signed).containsAll(SIGNATURE_FILES));
        Path out = signed.getParent().resolve("out.jar");

        JarWriteReport report = load(signed).write(out);

        Assert.assertEquals(report.problems(), List.of(), "nothing to report");
        Assert.assertEquals(report.removedSignatures(), List.of());
        Assert.assertEquals(JarComparison.differences(signed, out), List.of(), "the signature files are in place, as they were");
        String verification = JarFixtures.verification(out);
        Assert.assertTrue(verification.contains("jar verified."), "the signature of the output verifies:\n" + verification);
    }

    @Test
    public void testASignedJarWithAChangedClassIsWrittenUnsigned() throws Exception {
        Path signed = signedJar("jarwriter-changed");
        ClassSpace space = load(signed);
        ClassFileEntry alpha = space.node("pkg/Alpha").base().orElseThrow();
        byte[] original = alpha.originalBytes();
        JarWriterChangeTest.changeSourceFileName(alpha, "AlphaChanged.java");
        space.markChanged(alpha);
        Path out = signed.getParent().resolve("out.jar");

        JarWriteReport report = space.write(out);

        Assert.assertEquals(report.removedSignatures(), SIGNATURE_FILES, "the entries of the signature, by name");
        Assert.assertEquals(report.problems().size(), 2);
        for (JarWriteReport.Problem problem : report.problems()) {
            Assert.assertEquals(problem.code(), JarWriteReport.SIGNATURES_REMOVED);
            Assert.assertTrue(SIGNATURE_FILES.contains(problem.location()));
        }
        List<String> names = JarComparison.names(out);
        Assert.assertEquals(names, List.of("META-INF/MANIFEST.MF", "pkg/Alpha.class", "pkg/Beta.class", "META-INF/services/pkg.Service"),
                "everything but the signature files");
        Assert.assertFalse(java.util.Arrays.equals(JarWriterChangeTest.content(out, "pkg/Alpha.class"), original), "the changed class is written from its model");
        Assert.assertEquals(JarWriterChangeTest.content(out, "META-INF/MANIFEST.MF"), JarWriterChangeTest.content(signed, "META-INF/MANIFEST.MF"),
                "the manifest with its digests is not rewritten");
        String verification = JarFixtures.verification(out);
        Assert.assertTrue(verification.contains("jar is unsigned."), "the output is unsigned:\n" + verification);
    }

    @Test
    public void testAClassAddedByHandMakesASignedJarUnsigned() throws Exception {
        Path signed = signedJar("jarwriter-added");
        byte[] gamma = Files.readAllBytes(annotate4j.classfile.ClassFileFixtures.compileDirectory(
                java.util.Map.of("pkg/Gamma.java", "package pkg;\n\npublic class Gamma {\n}\n"), "--release", "8")
                .resolve("pkg/Gamma.class"));
        ClassSpace space = load(signed).addClass("pkg/Gamma", annotate4j.classfile.ClassFileFixtures.load(gamma));
        Path out = signed.getParent().resolve("out.jar");

        JarWriteReport report = space.write(out);

        Assert.assertEquals(report.removedSignatures(), SIGNATURE_FILES);
        Assert.assertFalse(JarComparison.names(out).contains("META-INF/FIXTURE.RSA"));
        Assert.assertEquals(JarComparison.names(out).get(JarComparison.names(out).size() - 1), "pkg/Gamma.class");
        String verification = JarFixtures.verification(out);
        Assert.assertTrue(verification.contains("jar is unsigned."), "the output is unsigned:\n" + verification);
    }

    @Test
    public void testOnlyTheSignatureFilesOfMetaInfAreNotCarriedOver() throws Exception {
        byte[] alpha = Files.readAllBytes(ClassSpaceTest.compiledClasses().resolve("pkg/Alpha.class"));
        // signature files under META-INF in every spelling, and files with such names elsewhere
        Path source = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/SIG-AB12", "an obsolete digest file".getBytes(StandardCharsets.UTF_8)))
                .add(JarFixtures.file("META-INF/lower.sf", "a signature file in lower case".getBytes(StandardCharsets.UTF_8)))
                .add(JarFixtures.file("META-INF/KEY.EC", new byte[]{1}))
                .add(JarFixtures.file("META-INF/KEY.DSA", new byte[]{2}))
                .add(JarFixtures.file("META-INF/KEY.RSA", new byte[]{3}))
                .add(JarFixtures.file("META-INF/KEY.SF", new byte[]{4}))
                .add(JarFixtures.file("META-INF/companies/x.sf", "not a signature file: not directly under META-INF".getBytes(StandardCharsets.UTF_8)))
                .add(JarFixtures.file("certs/y.rsa", "not a signature file: not under META-INF".getBytes(StandardCharsets.UTF_8)))
                .add(JarFixtures.file("pkg/Alpha.class", alpha))
                .write(Files.createTempDirectory("jarwriter-signature-names").resolve("source.jar"));

        // nothing changed: everything is carried over, whatever it is named
        ClassSpace unchanged = load(source);
        Path asItWas = source.getParent().resolve("as-it-was.jar");
        unchanged.write(asItWas);
        Assert.assertEquals(JarComparison.differences(source, asItWas), List.of());

        // a class changed: the six signature files under META-INF go, the two files elsewhere stay
        ClassFileEntry entry = unchanged.node("pkg/Alpha").base().orElseThrow();
        JarWriterChangeTest.changeSourceFileName(entry, "AlphaChanged.java");
        unchanged.markChanged(entry);
        Path out = source.getParent().resolve("out.jar");
        JarWriteReport report = unchanged.write(out);
        Assert.assertEquals(report.removedSignatures(), List.of("META-INF/SIG-AB12", "META-INF/lower.sf", "META-INF/KEY.EC",
                "META-INF/KEY.DSA", "META-INF/KEY.RSA", "META-INF/KEY.SF"), "by name, in the order of the entries");
        Assert.assertEquals(JarComparison.names(out), List.of("META-INF/companies/x.sf", "certs/y.rsa", "pkg/Alpha.class"));
    }
}
