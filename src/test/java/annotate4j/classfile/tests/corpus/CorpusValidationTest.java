package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.classfile.validation.Violation;
import annotate4j.core.bin.exceptions.FieldReadException;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * The validator of plan stage 3 on the corpus (plan task 4.2, acceptance criterion 5):
 * no rule of the validator reports an ERROR on any class file of the corpus — the corpus
 * is correct by construction, so an error is a bug of the model or of a rule. Every
 * WARNING is listed in the test output: a warning on a correct file is a bug of the rule
 * and must be fixed with a failing test first, so the expected number of warnings is
 * zero.
 */
public class CorpusValidationTest {

    @Test
    public void noRuleReportsAnErrorOnAnyCorpusFile() throws Exception {
        List<String> errors = new ArrayList<String>();
        List<String> warnings = new ArrayList<String>();
        List<CorpusFile> corpus = Corpus.files();
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            // the loads run in parallel: every file has its own loader and validator
            corpus.parallelStream().forEach(file -> {
                List<Violation> violations;
                try {
                    violations = ClassFileFixtures.validate(file.bytes());
                } catch (FieldReadException e) {
                    synchronized (errors) {
                        errors.add(file.describe() + ": the file does not load: " + e.getMessage());
                    }
                    return;
                }
                for (Violation violation : violations) {
                    String line = file.describe() + ": " + violation.ruleId() + " " + violation.location()
                            + ": " + violation.message();
                    synchronized (errors) {
                        if (violation.severity() == Violation.Severity.ERROR) {
                            errors.add(line);
                        } else {
                            warnings.add(line);
                        }
                    }
                }
            });
        }
        int files = corpus.size();
        errors.sort(null);
        warnings.sort(null);
        System.out.println("[corpus] the validator checked " + files + " files: " + errors.size()
                + " errors, " + warnings.size() + " warnings");
        for (String warning : warnings) {
            System.out.println("[corpus] WARNING " + warning);
        }
        Assert.assertTrue(errors.isEmpty(), "the validator reports " + errors.size()
                + " errors on the corpus:\n" + String.join("\n", errors));
    }
}
