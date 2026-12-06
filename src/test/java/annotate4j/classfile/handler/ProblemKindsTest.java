package annotate4j.classfile.handler;

import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

/**
 * Problems are counted per kind, each kind keeps three examples, and the printout lists the
 * most frequent kind first.
 *
 * @author Eugene Savin
 */
public class ProblemKindsTest {

    @Test
    public void testProblemsOfOneKindAreCountedTogetherAndKeepThreeExamples() {
        ProblemKinds kinds = new ProblemKinds();
        Assert.assertTrue(kinds.isEmpty());
        Assert.assertEquals(kinds.total(), 0);
        for (int i = 0; i < 5; i++) {
            kinds.add("same kind", "example " + i);
        }
        kinds.add("another kind", "elsewhere");

        Assert.assertFalse(kinds.isEmpty());
        Assert.assertEquals(kinds.total(), 6);
        String printed = printed(kinds);
        Assert.assertTrue(printed.contains("       5  same kind\n"), printed);
        Assert.assertTrue(printed.contains("         e.g. example 0\n         e.g. example 1\n         e.g. example 2\n"), printed);
        Assert.assertFalse(printed.contains("example 3"), "only three examples are kept: " + printed);
        Assert.assertTrue(printed.contains("       1  another kind\n         e.g. elsewhere\n"), printed);
        Assert.assertTrue(printed.indexOf("5  same kind") < printed.indexOf("1  another kind"),
                "the most frequent kind comes first: " + printed);
    }

    @Test
    public void testTheKindsBeyondTheFortiethAreSummedUpInOneLine() {
        ProblemKinds kinds = new ProblemKinds();
        for (int i = 0; i < 45; i++) {
            kinds.add("kind " + i, "example " + i);
        }
        String printed = printed(kinds);
        Assert.assertTrue(printed.endsWith("       5  ... and 5 more kinds with 5 problems in total\n"), printed);
        int kindLines = 0;
        for (String line : printed.split("\n")) {
            if (line.startsWith("       1  kind ")) {
                kindLines++;
            }
        }
        Assert.assertEquals(kindLines, 40, printed);
    }

    private static String printed(ProblemKinds kinds) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        kinds.print(new PrintStream(out, true));
        return out.toString();
    }
}
