package annotate4j.classfile.tests.docs;

import annotate4j.classfile.validation.RuleBasedClassFileValidator;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Documentation test of the documentation contract: the rules of
 * {@code docs/update-documents.md} are checked, not only written down. Modeled after
 * {@code ReadmeQuickstartTest} of annotate4j-core.
 * <ul>
 * <li>(a) the docs root holds exactly the declared entries, and the module layout of
 * {@code functions/} and {@code design/} is well formed: module indexes
 * {@code <module>.md} next to module directories {@code <module>/} whose documents are
 * named {@code <number>-<name>.md} with unique numbers;</li>
 * <li>(b) every relative link of the root {@code README.md} and of every document under
 * {@code docs/} resolves;</li>
 * <li>(c) every cited {@code src/...} path exists in the tree;</li>
 * <li>(d) the hub {@code docs/PROJECT.md} keeps its two navigation sections and links
 * every module index, and every module index links each document of its module;</li>
 * <li>(e) every {@code id()} of the rules of {@link RuleBasedClassFileValidator} is named in
 * the rule tables of the validator documents with the same rule class, the same level and
 * the same paragraphs of the specification as in the rule table of the root
 * {@code README.md} — the level is compared with {@code severity()} of the rule and the
 * paragraphs with the Javadoc of the rule;</li>
 * <li>(f) every fenced {@code java} block that declares a {@code public class}, in the root
 * {@code README.md} and in {@code docs/functions/}, compiles against the current API and
 * runs its {@code main}.</li>
 * </ul>
 *
 * @author Eugene Savin
 */
public class DocumentationTest {

    /** What the docs root may hold: nothing else belongs there. */
    private static final Set<String> DOCS_ROOT_ENTRIES =
            Set.of("README.md", "PROJECT.md", "update-documents.md", "maintaining.md",
                    "project-conventions.md", "functions", "design");

    /** {@code 01-class-file-loading-and-dumping.md}: a number, a hyphen, lower-case words. */
    private static final Pattern DOC_NAME = Pattern.compile("\\d+-[a-z0-9]+(?:-[a-z0-9]+)*\\.md");

    /** {@code classfile-validation.md}: a module index, lower-case words, no number. */
    private static final Pattern MODULE_NAME = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*\\.md");

    /** A markdown link; an image ({@code ![...]}) is not a navigation link. */
    private static final Pattern LINK = Pattern.compile("(?!!)\\[[^]]*]\\(\\s*([^)\\s]+)\\s*(?:\"[^\"]*\")?\\s*\\)");

    /** A repository path as the docs cite it: {@code src/main/java/.../File.java}. */
    private static final Pattern SOURCE_PATH = Pattern.compile("(?<![A-Za-z0-9_./-])src/[A-Za-z0-9/._-]+");

    private static final Pattern JAVA_BLOCK = Pattern.compile("(?s)```java\\R(.*?)```");

    private static final Pattern PUBLIC_CLASS = Pattern.compile("public\\s+(?:final\\s+)?class\\s+(\\w+)");

    /** A row of a rule table of the validator documents: {@code | `V-01` | `SomeRule` | warning | §4.1 | ... |}. */
    private static final Pattern RULE_ROW = Pattern.compile(
            "^\\|\\s*`([VS]-\\d\\d)`\\s*\\|\\s*`(\\w+)`\\s*\\|\\s*(\\w+)\\s*\\|\\s*([^|]*?)\\s*\\|");

    /** A row of the compact rule table of the root README: {@code | V-01 | warning | §4.1 | ... |}. */
    private static final Pattern README_RULE_ROW = Pattern.compile(
            "^\\|\\s*([VS]-\\d\\d)\\s*\\|\\s*(\\w+)\\s*\\|\\s*([^|]*?)\\s*\\|");

    /** A section or table of the specification as the rule tables cite it: {@code 4.7.29}, {@code 4.4-C}. */
    private static final Pattern SPEC_REFERENCE = Pattern.compile("\\d+(?:\\.\\d+)+(?:-[A-Z])?");

    private static final String HUB = "docs/PROJECT.md";

    /** The documents that hold the rule tables of the validator, one per rule group. */
    private static final List<String> VALIDATOR_DOCS = List.of(
            "functions/classfile-validation/04-version-rules.md",
            "functions/classfile-validation/05-structural-rules.md");

    @Test
    public void testTheDocsRootHoldsExactlyTheDeclaredEntries() throws IOException {
        Path docs = basedir().resolve("docs");
        Assert.assertTrue(Files.isDirectory(docs), "the documentation skeleton is missing: " + docs
                + " does not exist");
        Set<String> root = new TreeSet<>();
        try (Stream<Path> children = Files.list(docs)) {
            children.forEach(child -> {
                if (!child.getFileName().toString().startsWith(".")) {
                    root.add(child.getFileName().toString());
                }
            });
        }
        Assert.assertEquals(root, DOCS_ROOT_ENTRIES, "the docs root must hold exactly " + DOCS_ROOT_ENTRIES + ": " + docs);

        for (String directory : List.of("functions", "design")) {
            List<Path> entries;
            try (Stream<Path> children = Files.list(docs.resolve(directory))) {
                entries = children.sorted().toList();
            }
            Assert.assertFalse(entries.isEmpty(), "docs/" + directory + " holds no document");
            for (Path entry : entries) {
                String name = entry.getFileName().toString();
                if (Files.isDirectory(entry)) {
                    Assert.assertTrue(MODULE_NAME.matcher(name + ".md").matches(),
                            "the module directory docs/" + directory + "/" + name + " must be named <module>, lower-case words");
                    Path index = docs.resolve(directory).resolve(name + ".md");
                    Assert.assertTrue(Files.isRegularFile(index),
                            "the module docs/" + directory + "/" + name + " has no index next to it: " + shown(index));
                    Set<Integer> numbers = new TreeSet<>();
                    List<Path> leaves;
                    try (Stream<Path> children = Files.list(entry)) {
                        leaves = children.sorted().toList();
                    }
                    Assert.assertFalse(leaves.isEmpty(),
                            "the module directory docs/" + directory + "/" + name + " holds no document");
                    for (Path leaf : leaves) {
                        String leafName = leaf.getFileName().toString();
                        Assert.assertTrue(Files.isRegularFile(leaf),
                                "docs/" + directory + "/" + name + " holds documents only, no subfolder: " + leafName);
                        Assert.assertTrue(DOC_NAME.matcher(leafName).matches(),
                                "the name of docs/" + directory + "/" + name + "/" + leafName
                                        + " must be <number>-<name>.md, lower-case words");
                        int number = Integer.parseInt(leafName.substring(0, leafName.indexOf('-')));
                        Assert.assertTrue(numbers.add(number),
                                "the number " + number + " is used twice in docs/" + directory + "/" + name + ": " + leafName);
                    }
                } else {
                    Assert.assertTrue(MODULE_NAME.matcher(name).matches(),
                            "the name of docs/" + directory + "/" + name + " must be <module>.md, lower-case words");
                }
            }
        }
    }

    @Test
    public void testEveryRelativeLinkResolves() throws IOException {
        List<Path> documents = documentedFiles();
        for (Path document : documents) {
            // the fenced blocks hold templates and snippets, not navigation
            Matcher matcher = LINK.matcher(withoutFencedBlocks(read(document)));
            int found = 0;
            while (matcher.find()) {
                String target = matcher.group(1);
                if (target.startsWith("http://") || target.startsWith("https://") || target.startsWith("mailto:")
                        || target.startsWith("#")) {
                    continue;
                }
                found++;
                int anchor = target.indexOf('#');
                if (anchor >= 0) {
                    target = target.substring(0, anchor);
                }
                Path resolved = document.getParent().resolve(target).normalize();
                Assert.assertTrue(Files.exists(resolved), document + " links to a path that does not exist: " + target
                        + " (resolved to " + basedir().relativize(resolved) + ")");
            }
            Assert.assertTrue(found > 0, document + " links to no document of the repository");
        }
    }

    @Test
    public void testEveryCitedSourcePathExists() throws IOException {
        for (Path document : documentedFiles()) {
            Matcher matcher = SOURCE_PATH.matcher(read(document));
            while (matcher.find()) {
                // a sentence may end right after the path: the final dot is punctuation, not part of it
                String cited = matcher.group().replaceAll("[.,]+$", "");
                Path path = basedir().resolve(cited);
                Assert.assertTrue(Files.exists(path), document + " cites a path that does not exist in the tree: " + cited);
            }
        }
    }

    @Test
    public void testEveryDocumentIsLinkedFromTheHub() throws IOException {
        Path docs = basedir().resolve("docs");
        Path hubDocument = docs.resolve("PROJECT.md");
        Assert.assertTrue(Files.isRegularFile(hubDocument),
                "the navigation hub of the documentation is missing: " + shown(hubDocument));
        String hub = read(hubDocument);
        Assert.assertTrue(hub.contains("## Function Documentation"),
                HUB + " must keep its navigation section \"## Function Documentation\"");
        Assert.assertTrue(hub.contains("## Technical Design Documents"),
                HUB + " must keep its navigation section \"## Technical Design Documents\"");
        Set<String> linked = new TreeSet<>();
        Matcher matcher = LINK.matcher(hub);
        while (matcher.find()) {
            String target = matcher.group(1);
            if (!target.startsWith("http://") && !target.startsWith("https://")) {
                linked.add(target.startsWith("#") ? target : docs.resolve(target).normalize().getFileName().toString());
            }
        }
        for (String directory : List.of("functions", "design")) {
            try (Stream<Path> children = Files.list(docs.resolve(directory))) {
                for (Path entry : children.sorted().toList()) {
                    String name = entry.getFileName().toString();
                    if (Files.isDirectory(entry)) {
                        Path index = docs.resolve(directory).resolve(name + ".md");
                        Assert.assertTrue(Files.isRegularFile(index),
                                "the module docs/" + directory + "/" + name + " has no index next to it: " + shown(index));
                        Assert.assertTrue(linked.contains(name + ".md"),
                                HUB + " must link the module index docs/" + directory + "/" + name + ".md");
                        Set<String> indexLinked = new TreeSet<>();
                        Matcher indexMatcher = LINK.matcher(read(index));
                        while (indexMatcher.find()) {
                            String target = indexMatcher.group(1);
                            if (!target.startsWith("http://") && !target.startsWith("https://")) {
                                indexLinked.add(index.getParent().resolve(target).normalize()
                                        .getFileName().toString());
                            }
                        }
                        try (Stream<Path> leaves = Files.list(entry)) {
                            for (Path leaf : leaves.sorted().toList()) {
                                Assert.assertTrue(indexLinked.contains(leaf.getFileName().toString()),
                                        shown(index) + " must link its document " + directory + "/" + name + "/"
                                                + leaf.getFileName());
                            }
                        }
                    } else {
                        Assert.assertTrue(linked.contains(name),
                                HUB + " must link the document docs/" + directory + "/" + name);
                    }
                }
            }
        }
    }

    @Test
    public void testEveryRuleOfTheValidatorIsDocumentedWithItsLevelAndItsParagraphs() throws IOException {
        Map<String, Row> readme = ruleRows(basedir().resolve("README.md"), true);
        Map<String, Row> documented = new TreeMap<>();
        Map<String, Path> origin = new LinkedHashMap<>();
        for (String validatorDoc : VALIDATOR_DOCS) {
            Path document = basedir().resolve("docs").resolve(validatorDoc);
            for (Map.Entry<String, Row> entry : ruleRows(document, false).entrySet()) {
                Assert.assertFalse(documented.containsKey(entry.getKey()),
                        document + " names rule " + entry.getKey() + " twice across the rule tables " + VALIDATOR_DOCS);
                documented.put(entry.getKey(), entry.getValue());
                origin.put(entry.getKey(), document);
            }
        }
        List<ValidationRule> rules = new RuleBasedClassFileValidator().rules();
        Assert.assertEquals(rules.size(), 22, "the validator holds the 22 rules V-01..V-16 and S-01..S-06");

        Map<String, Row> expected = new LinkedHashMap<>();
        for (ValidationRule rule : rules) {
            String id = rule.id();
            Path document = origin.get(id);
            String where = document == null ? String.join(" and ", VALIDATOR_DOCS) : shown(document);
            Row inReadme = readme.get(id);
            Assert.assertNotNull(inReadme, "the rule table of README.md must name rule " + id);
            Row inDoc = documented.get(id);
            Assert.assertNotNull(inDoc, where + " must name rule " + id + " in its rule table");
            String level = rule.severity() == Violation.Severity.ERROR ? "error" : "warning";
            String ruleClass = rule.getClass().getSimpleName();
            Assert.assertEquals(inDoc.ruleClass, ruleClass,
                    where + " names another rule class for " + id + " than the validator holds");
            Assert.assertEquals(inDoc.level, level, where + " gives rule " + id + " another level than severity()");
            Assert.assertEquals(inReadme.level, inDoc.level,
                    "README.md and " + where + " give rule " + id + " different levels");
            Assert.assertEquals(inReadme.spec, inDoc.spec, "README.md and " + where
                    + " cite different paragraphs of the specification for rule " + id);
            assertParagraphsAreInTheRule(id, rule, inDoc.spec, document);
            expected.put(id, inDoc);
        }
        Assert.assertEquals(readme.keySet(), expected.keySet(), "the rule table of README.md names other rules than the validator");
        Assert.assertEquals(documented.keySet(), expected.keySet(),
                "the rule tables " + VALIDATOR_DOCS + " name other rules than the validator");
    }

    @Test
    public void testJavaExamplesCompileAndRunAgainstTheCurrentApi() throws Exception {
        List<Path> documents = new ArrayList<>();
        documents.add(basedir().resolve("README.md"));
        Path functions = basedir().resolve("docs").resolve("functions");
        try (Stream<Path> files = Files.walk(functions)) {
            files.filter(Files::isRegularFile)
                    .filter(path -> !path.getFileName().toString().startsWith("."))
                    .sorted().forEach(documents::add);
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Assert.assertNotNull(compiler, "the documentation test needs a JDK (javax.tools.JavaCompiler)");
        Path workDir = Files.createTempDirectory("classfile-documentation-examples");
        try {
            int examples = 0;
            for (Path document : documents) {
                Assert.assertTrue(Files.isRegularFile(document), "the documentation skeleton of plan task 1.0 is missing: "
                        + shown(document) + " does not exist");
                for (String block : javaBlocks(read(document))) {
                    if (!block.contains("public class")) {
                        continue;      // a snippet that is not a complete example
                    }
                    examples++;
                    String className = compile(block, workDir, document);
                    if (block.contains("public static void main(String[]")) {
                        runMain(workDir, className, document);
                    }
                }
            }
            Assert.assertTrue(examples >= 2, "the README and docs/functions/ must hold runnable Java examples, found " + examples);
        } finally {
            deleteRecursively(workDir.toFile());
        }
    }

    // ---- the rules of the validator ----

    /** A row of a rule table: the rule class, the level as the table writes it and the paragraphs of the specification it cites. */
    private record Row(String ruleClass, String level, String spec) {
    }

    /** The rows of the rule table of a document, by rule id. */
    private static Map<String, Row> ruleRows(Path document, boolean readmeFormat) throws IOException {
        Assert.assertTrue(Files.isRegularFile(document), "the rule table is missing: " + document);
        Map<String, Row> rows = new TreeMap<>();
        for (String line : read(document).split("\\R")) {
            Matcher matcher = (readmeFormat ? README_RULE_ROW : RULE_ROW).matcher(line);
            if (matcher.lookingAt()) {
                String id = matcher.group(1);
                String ruleClass = readmeFormat ? null : matcher.group(2);
                String level = readmeFormat ? matcher.group(2) : matcher.group(3);
                String spec = readmeFormat ? matcher.group(3) : matcher.group(4);
                Assert.assertFalse(rows.containsKey(id), document + " names rule " + id + " twice in its rule table");
                rows.put(id, new Row(ruleClass, level.toLowerCase(Locale.ROOT), spec.trim()));
            }
        }
        return rows;
    }

    /** Every section and table the rule tables cite for a rule is cited by the Javadoc of the rule's source too. */
    private static void assertParagraphsAreInTheRule(String id, ValidationRule rule, String spec, Path document) throws IOException {
        Path source = basedir().resolve("src/main/java/annotate4j/classfile/validation/rule")
                .resolve(rule.getClass().getSimpleName() + ".java");
        Assert.assertTrue(Files.isRegularFile(source), "the source of rule " + id + " is not where the test expects it: " + source);
        String javadoc = read(source);
        Matcher matcher = SPEC_REFERENCE.matcher(spec);
        while (matcher.find()) {
            String reference = matcher.group();
            Assert.assertTrue(javadoc.contains(reference), shown(document) + " cites " + reference + " for rule " + id
                    + ", but the Javadoc of " + source.getFileName() + " does not: the rule table must follow the rule");
        }
    }

    // ---- files ----

    /** The root README.md and every document under docs/, in a fixed order. */
    private static List<Path> documentedFiles() throws IOException {
        Path docs = basedir().resolve("docs");
        Assert.assertTrue(Files.isDirectory(docs), "the documentation skeleton of plan task 1.0 is missing: " + docs
                + " does not exist");
        List<Path> documents = new ArrayList<>();
        documents.add(basedir().resolve("README.md"));
        try (Stream<Path> files = Files.walk(docs)) {
            files.filter(Files::isRegularFile)
                    .filter(path -> !path.getFileName().toString().startsWith("."))
                    .sorted().forEach(documents::add);
        }
        return documents;
    }

    /** The document without its fenced code blocks: a template inside them is not a link of the document. */
    private static String withoutFencedBlocks(String document) {
        return document.replaceAll("(?s)```.*?```", "");
    }

    private static List<String> javaBlocks(String document) {
        List<String> blocks = new ArrayList<>();
        Matcher matcher = JAVA_BLOCK.matcher(document);
        while (matcher.find()) {
            blocks.add(matcher.group(1));
        }
        return blocks;
    }

    private static String read(Path document) throws IOException {
        return Files.readString(document, StandardCharsets.UTF_8);
    }

    /** The repository root: the module directory surefire runs in. */
    private static Path basedir() throws IOException {
        return new File(System.getProperty("basedir", ".")).getCanonicalFile().toPath();
    }

    private static String compile(String source, Path workDir, Path document) throws IOException {
        Matcher matcher = PUBLIC_CLASS.matcher(source);
        Assert.assertTrue(matcher.find(), shown(document) + " has a Java example that declares no public class");
        String className = matcher.group(1);
        Path sourceFile = workDir.resolve(className + ".java");
        Files.writeString(sourceFile, source, StandardCharsets.UTF_8);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int result = compiler.run(null, null, null,
                "-classpath", System.getProperty("java.class.path"),
                "-d", workDir.toString(),
                sourceFile.toString());
        Assert.assertEquals(result, 0, "the Java example " + className + " of " + shown(document)
                + " must compile against the current public API");
        return className;
    }

    /**
     * Runs the main method of an example. Core logs one WARNING per load tree for a
     * structure without a `setConstantPoolList` setter — expected for a class file — so
     * the logger of core is silenced while the example runs, as the corpus tests do.
     */
    private static void runMain(Path classesDir, String className, Path document) throws Exception {
        Logger logger = Logger.getLogger("annotate4j.core");
        Level level = logger.getLevel();
        logger.setLevel(Level.SEVERE);
        try {
            URL[] urls = {classesDir.toUri().toURL()};
            try (URLClassLoader loader = new URLClassLoader(urls, DocumentationTest.class.getClassLoader())) {
                Class<?> example = Class.forName(className, true, loader);
                Method main = example.getMethod("main", String[].class);
                try {
                    main.invoke(null, (Object) new String[0]);
                } catch (InvocationTargetException e) {
                    Assert.fail("the Java example " + className + " of " + shown(document)
                            + " failed at run time: " + e.getCause(), e.getCause());
                }
            }
        } finally {
            logger.setLevel(level);
        }
    }

    /** The path of a document as the assertion messages name it: relative to the repository root. */
    private static String shown(Path document) throws IOException {
        return basedir().relativize(document).toString();
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        if (!file.delete() && file.exists()) {
            file.deleteOnExit();
        }
    }
}
