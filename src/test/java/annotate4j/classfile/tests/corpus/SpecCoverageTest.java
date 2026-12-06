package annotate4j.classfile.tests.corpus;

import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * The specification coverage of plan task 4.2: over the union of the corpus every
 * construction of the tables of chapter 4 of the JVM specification, SE 25, occurs — all
 * 17 constant pool tags, all 30 predefined attributes each in every location table 4.7-C
 * allows, all 7 stack map frame kinds, all 9 verification type tags, all 22
 * {@code target_type} values of type annotations and all 13 {@code element_value} tags.
 * The coverage matrix the test writes to {@code target/spec-coverage.md} is the matrix of
 * the README (plan task 5.1).
 */
public class SpecCoverageTest {

    @Test
    public void everyConstructionOfTheSpecificationOccursInTheCorpus() throws Exception {
        SpecCoverage coverage = SpecCoverage.over(Corpus.files());
        Path matrix = Paths.get("target", "spec-coverage.md");
        Files.createDirectories(matrix.getParent());
        Files.writeString(matrix, coverage.matrix(), StandardCharsets.UTF_8);
        List<String> missing = coverage.missing();
        Assert.assertTrue(missing.isEmpty(), "the corpus does not cover " + missing.size()
                + " constructions of the specification:\n" + String.join("\n", missing)
                + "\n(the full matrix is in " + matrix.toAbsolutePath() + ")");
        System.out.println("[corpus] the specification coverage matrix is in " + matrix.toAbsolutePath());
    }
}
