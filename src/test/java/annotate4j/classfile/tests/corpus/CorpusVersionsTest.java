package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The version coverage of the corpus (plan task 4.2, decisions D4 and D7): at least one
 * class file of every version from 48.0 to 69.0 and at least one file of 69.65535. One
 * test invocation checks one version. A version the running JDK can not compile — 66.0
 * and newer and 69.65535 on JDK 21, 51.0 where no JDK 17 is installed — is reported as
 * skipped with the reason, never silently missing and never a failure; on JDK 25 every
 * version of the range must be present.
 */
public class CorpusVersionsTest {

    /** The versions the corpus must contain: every major from 48 to 69 at minor 0, and 69.65535. */
    @DataProvider(name = "versions")
    public static Object[][] versions() {
        List<Object[]> rows = new ArrayList<Object[]>();
        for (int major = 48; major <= 69; major++) {
            rows.add(new Object[]{major + ".0"});
        }
        rows.add(new Object[]{"69.65535"});
        return rows.toArray(new Object[0][]);
    }

    @Test(dataProvider = "versions")
    public void theCorpusContainsTheVersion(String version) throws Exception {
        Set<String> sourcesWithVersion = new LinkedHashSet<String>();
        for (CorpusFile file : Corpus.files()) {
            if (file.version().equals(version)) {
                sourcesWithVersion.add(file.origin());
            }
        }
        if (!sourcesWithVersion.isEmpty()) {
            System.out.println("[corpus] version " + version + ": " + String.join(", ", sourcesWithVersion));
            return;
        }
        String reason = unavailable(version);
        if (reason != null) {
            throw new SkipException(reason);
        }
        Assert.fail("the corpus must contain a class file of version " + version);
    }

    /**
     * Why the running JDK can not produce the version, or {@code null} when it can — then
     * a missing version is a failure of the corpus, not a property of the JDK.
     */
    private static String unavailable(String version) {
        int major = Integer.parseInt(version.substring(0, version.indexOf('.')));
        int minor = Integer.parseInt(version.substring(version.indexOf('.') + 1));
        if (major == 51 && minor == 0 && Corpus.jdk17Home().isEmpty()) {
            return "version 51.0 needs the javac of a JDK 17 (--release 7), and no JDK 17 was found "
                    + "(system property jdk17.home, environment JDK17_HOME, /usr/lib/jvm)";
        }
        if (major == 69 && minor == 65535 && Runtime.version().feature() != 25) {
            return "version 69.65535 needs --release 25 --enable-preview, which only JDK 25 accepts; "
                    + "the running JDK is " + Runtime.version().feature();
        }
        if (minor == 0 && major >= 52 && major - 44 > Corpus.release()) {
            return "version " + version + " needs --release " + (major - 44) + ", and the running JDK "
                    + Runtime.version().feature() + " compiles --release up to " + Corpus.release();
        }
        return null;
    }
}
