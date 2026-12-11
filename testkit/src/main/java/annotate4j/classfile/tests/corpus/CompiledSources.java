package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.classfile.tests.corpus.Corpus.Source;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The compiled sources of the corpus (plan task 4.1, item 3): for every release the
 * running compiler accepts ({@code --release 8} … {@code --release 25}, on JDK 21
 * therefore 8 … 21) one or more small sources that exercise the features of the release,
 * plus the sources the specification coverage of plan task 4.2 needs (every
 * {@code target_type} of table 4.7.20-A, every {@code element_value} tag, the attributes
 * of a record component), plus 51.0 from the {@code javac} of a JDK 17 and 69.65535 from
 * a preview source of Java 25. Everything is compiled once per JVM, when the corpus asks
 * for it the first time.
 */
final class CompiledSources {

    private CompiledSources() {
    }

    /** The compiled sources of the corpus for the running JDK. */
    static List<Source> compiledSources() {
        List<Source> sources = new ArrayList<Source>();
        for (int release = 8; release <= Corpus.release(); release++) {
            sources.add(new CompiledSource("compiled --release " + release, releaseSources(release),
                    "--release", Integer.toString(release), "-g"));
        }
        Optional<Path> jdk17 = Corpus.jdk17Home();
        if (jdk17.isPresent()) {
            sources.add(new JavacProcessSource("compiled --release 7 (JDK 17)", jdk17.get(),
                    release7Sources(), "--release", "7", "-g"));
        }
        if (Runtime.version().feature() == 25) {
            sources.add(new CompiledSource("compiled --release 25 --enable-preview", previewSources(),
                    "--release", "25", "--enable-preview", "-g"));
        }
        return sources;
    }

    /** The sources of one release: the feature source of the release and, for 8 and 16, the coverage sources. */
    private static Map<String, String> releaseSources(int release) {
        Map<String, String> sources = new LinkedHashMap<String, String>();
        switch (release) {
            case 8 -> {
                sources.put("Feature8.java", FEATURE_8);
                sources.put("TypeUse8.java", TYPE_USE_8);
                sources.put("AllValues8.java", ALL_VALUES_8);
            }
            case 9 -> {
                sources.put("module-info.java", "module corpus.nine {\n    requires java.base;\n}\n");
                sources.put("nine/Feature9.java", "package nine;\n\npublic class Feature9 {\n}\n");
            }
            case 10 -> sources.put("Feature10.java", """
                    public class Feature10 {
                        public static int answer() {
                            var value = 42;
                            var text = "answer";
                            return value + text.length();
                        }
                    }
                    """);
            case 11 -> sources.put("Feature11.java", """
                    public class Feature11 {
                        private int counter;

                        class Inner {
                            int read() {
                                return counter;     // a nestmate: NestHost / NestMembers
                            }
                        }

                        public static int answer() {
                            return java.util.List.of(1, 2).stream().mapToInt((var x) -> x + 1).sum();
                        }
                    }
                    """);
            case 14 -> sources.put("Feature14.java", """
                    public class Feature14 {
                        public static String day(int day) {
                            return switch (day) {   // a switch expression, final in 14
                                case 1 -> "one";
                                case 2 -> "two";
                                default -> {
                                    yield "many";
                                }
                            };
                        }
                    }
                    """);
            case 15 -> sources.put("Feature15.java",
                    "public class Feature15 {\n"
                            + "    public static final String TEXT = \"\"\"\n"
                            + "            a text block, final in 15\n"
                            + "            \"\"\";\n"
                            + "}\n");
            case 16 -> {
                sources.put("Feature16.java", """
                        public record Feature16(int x, int y) {
                            public static String describe(Object o) {
                                if (o instanceof Feature16 point) {     // final in 16
                                    return "point " + point.x();
                                }
                                return "other";
                            }
                        }
                        """);
                sources.put("Rec16.java", RECORD_COMPONENTS_16);
            }
            case 17 -> sources.put("Feature17.java", """
                    public sealed interface Feature17 permits Feature17Impl {
                    }

                    final class Feature17Impl implements Feature17 {
                    }
                    """);
            case 21 -> sources.put("Feature21.java", """
                    public class Feature21 {
                        record Point(int x, int y) { }

                        public static String describe(Object o) {
                            return switch (o) {                     // record patterns and pattern switch, final in 21
                                case Point(int x, int y) when x == y -> "diagonal";
                                case Point p -> "point";
                                default -> "other";
                            };
                        }
                    }
                    """);
            case 25 -> sources.put("Feature25.java", """
                    import module java.base;

                    public class Feature25 {
                        private final List<String> names;

                        public Feature25(String first) {
                            names = new ArrayList<>();              // a flexible constructor body, final in 25
                            if (first != null) {
                                names.add(first);
                            }
                            List.copyOf(names);
                        }
                    }
                    """);
            default -> sources.put("Feature" + release + ".java", plain(release));
        }
        return sources;
    }

    /** A source without a feature of its own: the version of the class file is the point. */
    private static String plain(int release) {
        return "public class Feature" + release + " {\n"
                + "    public static final int RELEASE = " + release + ";\n"
                + "\n"
                + "    public static int answer() {\n"
                + "        return RELEASE * 2;\n"
                + "    }\n"
                + "}\n";
    }

    /** Java 7 sources for {@code --release 7} of a JDK 17: class file version 51.0. */
    private static Map<String, String> release7Sources() {
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("Feature7.java", """
                import java.io.StringReader;

                public class Feature7 {
                    public static int answer(String key) {
                        int result = 0b101;                         // binary literals, Java 7
                        switch (key) {                              // strings in switch, Java 7
                            case "one":
                                result += 1_000_000;                // underscores in numbers, Java 7
                                break;
                            default:
                                result += 2;
                        }
                        try (StringReader reader = new StringReader(key)) {  // try-with-resources, Java 7
                            result += reader.read();
                        } catch (java.io.IOException | IllegalStateException e) {   // multi-catch, Java 7
                            result -= 1;
                        }
                        java.util.List<String> list = new java.util.ArrayList<>();  // the diamond, Java 7
                        return result + list.size();
                    }
                }
                """);
        return sources;
    }

    /** The preview source of Java 25: primitive patterns (JEP 507) give 69.65535. */
    private static Map<String, String> previewSources() {
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("PrimitivePattern25.java", """
                public class PrimitivePattern25 {
                    public static String describe(Object o) {
                        if (o instanceof int i) {       // a primitive pattern, preview in 25
                            return "int " + i;
                        }
                        if (o instanceof long l) {
                            return "long " + l;
                        }
                        return "other";
                    }
                }
                """);
        return sources;
    }

    /** Compiles in-process with the system Java compiler. */
    private static final class CompiledSource implements Source {
        private final String name;
        private final Map<String, String> sources;
        private final String[] options;
        private List<CorpusFile> files;

        private CompiledSource(String name, Map<String, String> sources, String... options) {
            this.name = name;
            this.sources = sources;
            this.options = options;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public synchronized List<CorpusFile> files() throws IOException {
            if (files == null) {
                files = new ArrayList<CorpusFile>();
                Path classes = ClassFileFixtures.compileDirectory(sources, options);
                collect(name, classes, files);
            }
            return files;
        }
    }

    /** Compiles with the {@code javac} of another JDK home, as a process. */
    private static final class JavacProcessSource implements Source {
        private final String name;
        private final Path javac;
        private final Map<String, String> sources;
        private final String[] options;
        private List<CorpusFile> files;

        private JavacProcessSource(String name, Path jdkHome, Map<String, String> sources, String... options) {
            this.name = name;
            this.javac = jdkHome.resolve("bin").resolve("javac");
            this.sources = sources;
            this.options = options;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public synchronized List<CorpusFile> files() throws IOException {
            if (files == null) {
                Path directory = Files.createTempDirectory("annotate4j-corpus-javac");
                Path classes = directory.resolve("classes");
                Files.createDirectories(classes);
                List<String> command = new ArrayList<String>();
                command.add(javac.toString());
                command.add("-encoding");
                command.add("UTF-8");
                command.add("-Xlint:-options");
                command.addAll(List.of(options));
                command.add("-d");
                command.add(classes.toString());
                for (Map.Entry<String, String> source : sources.entrySet()) {
                    Path file = directory.resolve("sources").resolve(source.getKey());
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, source.getValue(), StandardCharsets.UTF_8);
                    command.add(file.toString());
                }
                Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
                String output;
                try {
                    output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    if (process.waitFor() != 0) {
                        throw new IOException("the sources must compile, " + javac + " failed: " + output);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("the compiler was interrupted", e);
                }
                files = new ArrayList<CorpusFile>();
                collect(name, classes, files);
            }
            return files;
        }
    }

    private static void collect(String origin, Path classes, List<CorpusFile> into) throws IOException {
        List<Path> classFiles;
        try (var stream = Files.walk(classes)) {
            classFiles = stream.filter(p -> p.toString().endsWith(".class")).sorted().toList();
        }
        for (Path classFile : classFiles) {
            into.add(new CorpusFile(origin, classes.relativize(classFile).toString(),
                    Files.readAllBytes(classFile)));
        }
    }

    /**
     * The features of Java 8, compiled with {@code --release 8}: a lambda and a method
     * reference (both {@code invokedynamic} with a {@code LambdaMetafactory} bootstrap),
     * a default and a static method of an interface, a repeated annotation.
     */
    private static final String FEATURE_8 = """
            import java.lang.annotation.ElementType;
            import java.lang.annotation.Repeatable;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;
            import java.util.function.Supplier;

            @Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Repeatable(Marks.class)
            @interface Twice { }

            @Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME)
            @interface Marks { Twice[] value(); }

            public interface Feature8 {
                default int twice(int x) {
                    return 2 * x;
                }

                @Twice @Twice
                static int answer() {
                    Supplier<String> constructor = String::new;     // a method reference, Java 8
                    Supplier<String> empty = () -> "";              // a lambda, Java 8
                    return constructor.get().length() + empty.get().length();
                }
            }
            """;

    /**
     * Every {@code target_type} of table 4.7.20-A of the JVM specification, compiled with
     * {@code --release 8}: type parameters and their bounds of a class and of a method,
     * the supertype, a field, a return type, a receiver, a formal parameter, a throws
     * clause, local and resource variables, a catch parameter, instanceof, a class
     * instance creation, a constructor and a method reference, a cast and the type
     * arguments of a generic constructor, a generic method and their references. The
     * source was verified against an independent scanner: the 22 values occur.
     */
    private static final String TYPE_USE_8 = """
            import java.io.StringReader;
            import java.lang.annotation.ElementType;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.List;
            import java.util.function.Function;
            import java.util.function.Supplier;

            @Target(ElementType.TYPE_USE) @Retention(RetentionPolicy.RUNTIME) @interface TA { }
            @Target(ElementType.TYPE_USE) @Retention(RetentionPolicy.CLASS) @interface TB { }

            public class TypeUse8<@TA T extends @TA Number> extends @TA Object implements java.io.@TB Serializable {

                @TA String field;

                void receiver(@TA TypeUse8<T> this) { }

                <@TB U extends @TB Number> @TA String method(@TA String parameter) throws @TA Exception {
                    @TA String local = parameter;
                    @TB String invisibleLocal = local;
                    try (@TA StringReader reader = new @TA StringReader(local)) {
                        reader.read();
                    } catch (@TA Exception e) {
                        throw e;
                    }
                    if (local instanceof @TA String) {
                        Object unchecked = items();
                        local = ((List<@TA String>) unchecked).get(0);
                    }
                    Object created = new ArrayList<@TA String>();
                    Object genericCreated = new <@TA String> Box("x");
                    Function<String, Box> genericConstructorReference = Box::<@TA String>new;
                    Supplier<String> constructor = @TA String::new;
                    Supplier<TypeUse8<T>> genericConstructor = TypeUse8<@TA T>::new;
                    Function<String, Integer> byName = @TA String::length;
                    Supplier<List<String>> byIdentifier = Collections::<@TA String>emptyList;
                    Object invoked = this.<@TA String>generic("x");
                    return local + invisibleLocal + created + genericCreated + genericConstructorReference + constructor
                            + genericConstructor + byName + byIdentifier + invoked;
                }

                <X> X generic(X value) { return value; }

                static class Box {
                    <X> Box(X value) { }
                }

                List<@TA String> items() { return null; }
            }
            """;

    /**
     * Every {@code element_value} tag of section 4.7.16.1 of the JVM specification in the
     * defaults of one annotation type, compiled with {@code --release 8}: the primitive
     * constants B C D F I J S Z, a string, an enum, a class, an array and a nested
     * annotation.
     */
    private static final String ALL_VALUES_8 = """
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;

            enum En { A, B }

            @Retention(RetentionPolicy.RUNTIME) @interface Nested { int value() default 0; }

            @Retention(RetentionPolicy.RUNTIME) @interface AllValues {
                byte b() default 1;
                char c() default 'x';
                double d() default 1.5;
                float f() default 2.5f;
                int i() default 3;
                long j() default 4L;
                short s() default 5;
                boolean z() default true;
                String str() default "s";
                En e() default En.A;
                Class<?> cl() default String.class;
                int[] arr() default {1, 2};
                Nested n() default @Nested(7);
            }

            @AllValues
            public class AllValues8 {
            }
            """;

    /**
     * The attributes of a record component (table 4.7-C of the JVM specification),
     * compiled with {@code --release 16}: annotations visible and invisible at run time
     * on the component itself and on its type, and the {@code Signature} of a generic
     * component.
     */
    private static final String RECORD_COMPONENTS_16 = """
            import java.lang.annotation.ElementType;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;
            import java.util.List;

            @Target(ElementType.TYPE_USE) @Retention(RetentionPolicy.RUNTIME) @interface RAv { }
            @Target(ElementType.TYPE_USE) @Retention(RetentionPolicy.CLASS) @interface RAc { }
            @Target(ElementType.RECORD_COMPONENT) @Retention(RetentionPolicy.RUNTIME) @interface RCv { }
            @Target(ElementType.RECORD_COMPONENT) @Retention(RetentionPolicy.CLASS) @interface RCc { }

            public record Rec16<@RAv T>(@RCv @RCc @RAv List<@RAv String> items, @RAc T other) { }
            """;
}
