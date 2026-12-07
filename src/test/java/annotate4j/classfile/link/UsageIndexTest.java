package annotate4j.classfile.link;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.SharedPoolFixtures;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.utils.Descriptors;
import annotate4j.classfile.utils.Signatures;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

/**
 * The index of the uses of a class and of a member, and the post-link snapshot (plan task
 * 3.5).
 * <ul>
 * <li>(a) {@code mentions} lists every place a class is named: a class literal of an
 *     annotation, a literal inside a nested annotation, and the suffix form of a signature
 *     — {@code Luse/Outer<TT;>.Inner;} names {@code use/Outer} although the class type is
 *     read as {@code use/Outer$Inner}; an independent walk of the sites of the fixture
 *     with the public text utilities must find the same places and no other;</li>
 * <li>(b) {@code uses} of a method declared in an ancestor lists the references that name
 *     it through the descendant and the invocation sites where it is selected;</li>
 * <li>(c) an annotation element and an {@code EnclosingMethod} are in the index with
 *     their owner; a dynamic call site that shares its {@code NameAndType} with a method
 *     reference is not a use of the method;</li>
 * <li>(g) the snapshot holds physical keys with the identity of the multi-release file
 *     and a deterministic address for every use, and it can be mapped through a renaming;</li>
 * <li>(d) a file with a {@code code[]} the model can not decode is opaque: the uses of
 *     its references have an unknown kind, and the file reports {@code E-UNPARSABLE-CODE}
 *     at the address of the method.</li>
 * </ul>
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class UsageIndexTest {

    private static final String USE = "use/";

    private static final Map<String, String> SOURCES = sources(
            "Base", "public class Base {\n    public int inherited() {\n        return 1;\n    }\n\n"
                    + "    public static int helper() {\n        return 2;\n    }\n}\n",
            "Sub", "public class Sub extends Base {\n    int call() {\n        return inherited();\n    }\n\n"
                    + "    static int stat() {\n        return helper();\n    }\n}\n",
            "Other", "public class Other {\n    int viaBase(Base b) {\n        return b.inherited();\n    }\n\n"
                    + "    int viaSub(Sub s) {\n        return s.inherited();\n    }\n}\n",
            "Level", "enum Level {\n    LOW, HIGH\n}\n",
            "Marker", """
                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;

                    @Retention(RetentionPolicy.RUNTIME)
                    public @interface Marker {
                        String name();

                        Level level() default Level.LOW;

                        Class<?> type() default Object.class;

                        Nested nested() default @Nested(name = "x");
                    }
                    """,
            "Nested", """
                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;

                    @Retention(RetentionPolicy.RUNTIME)
                    public @interface Nested {
                        String name();

                        Class<?> type() default Object.class;
                    }
                    """,
            "Annotated", """
                    import java.util.List;

                    @Marker(name = "m", level = Level.HIGH, type = Sub.class, nested = @Nested(name = "n", type = Sub.class))
                    public class Annotated {
                        @Marker(name = "field", type = Sub.class)
                        public int field;
                        public List<Sub> generic;

                        void method(@Marker(name = "param", type = Base.class) int p) {
                        }
                    }
                    """,
            "Enclosed", "public class Enclosed {\n    Object make() {\n        class Local {\n        }\n"
                    + "        return new Local();\n    }\n}\n",
            "Outer", """
                    public class Outer<T> {
                        public class Inner {
                            Inner self;
                            Outer<T>.Inner other() {
                                return null;
                            }
                        }

                        static class StaticInner {
                            Outer<String>.Inner typed;
                        }

                        Object anon = new Object() {
                            Inner inner;
                        };
                    }
                    """);

    private static ClassSpace space;
    private static Linker linker;

    @BeforeClass
    public void buildTheFixture() throws Exception {
        space = ClassSpace.load(ClassFileFixtures.compileDirectory(SOURCES, "--release", "11"));
        linker = space.linker();
    }

    // ---- (a) mentions ----

    @Test
    public void testMentionsListsEveryPlaceAClassIsNamed() {
        // the class literal of an annotation, at the class, at a field and at a parameter, and inside a nested annotation
        List<String> sub = addresses(linker.mentions(USE + "Sub"));
        String annotated = where(USE + "Annotated") + " / ";
        Assert.assertTrue(sub.contains(annotated + "class / attribute «RuntimeVisibleAnnotations» / annotations[0]"
                + " / element_value_pairs[2] «type» / value"), String.join("\n", sub));
        Assert.assertTrue(sub.contains(annotated + "class / attribute «RuntimeVisibleAnnotations» / annotations[0]"
                + " / element_value_pairs[3] «nested» / value / element_value_pairs[1] «type» / value"), "the nested annotation");
        Assert.assertTrue(sub.contains(annotated + "field #1 «field» / attribute «RuntimeVisibleAnnotations» / annotations[0]"
                + " / element_value_pairs[1] «type» / value"), String.join("\n", sub));
        // the class literal of the annotation of a parameter names Base here
        Assert.assertTrue(addresses(linker.mentions(USE + "Base")).contains(annotated + "method #2 «method» (I)"
                + " / attribute «RuntimeVisibleParameterAnnotations» / parameter_annotations[0] / annotations[0]"
                + " / element_value_pairs[1] «type» / value"), "the annotation of the parameter");
        // the name of the class in the pool, and the signature of the field of a list of it
        Assert.assertEquals(sub.stream().filter(location -> location.startsWith(annotated) && location.endsWith(" / field #2 «generic» / attribute «Signature»")).count(), 1);
        // a class literal of an annotation is a return descriptor, and makes no CONSTANT_Class_info entry: the four
        // places above are every place the file names the class
        Assert.assertEquals(sub.stream().filter(location -> location.startsWith(annotated)).count(), 4, String.join("\n", sub));

        // the suffix form of a signature names the outer class on its own: Luse/Outer<TT;>.Inner;
        List<String> outer = addresses(linker.mentions(USE + "Outer"));
        Assert.assertTrue(outer.contains(where(USE + "Outer$Inner") + " / field #1 «self» / attribute «Signature»"), String.join("\n", outer));
        Assert.assertTrue(outer.contains(where(USE + "Outer$Inner") + " / method #2 «other» () / attribute «Signature»"), String.join("\n", outer));
        Assert.assertTrue(outer.contains(where(USE + "Outer$StaticInner") + " / field #1 «typed» / attribute «Signature»"), String.join("\n", outer));
        Assert.assertTrue(outer.contains(where(USE + "Outer$1") + " / field #1 «inner» / attribute «Signature»"), String.join("\n", outer));
        // and the inner class is named by the same signature, by its full binary name
        Assert.assertTrue(addresses(linker.mentions(USE + "Outer$Inner")).stream()
                .anyMatch(location -> location.equals(where(USE + "Outer$StaticInner") + " / field #1 «typed» / attribute «Signature»")));
    }

    @Test
    public void testMentionsAreWhatAnIndependentWalkOfTheSitesFinds() {
        Set<String> names = Set.of(USE + "Sub", USE + "Base", USE + "Other", USE + "Outer", USE + "Outer$Inner", USE + "Outer$1",
                USE + "Level", USE + "Marker", USE + "Nested", USE + "Enclosed", "java/util/List", "java/lang/Object");
        Map<String, Set<String>> expected = new LinkedHashMap<String, Set<String>>();
        for (String name : names) {
            expected.put(name, new LinkedHashSet<String>());
        }
        for (ClassFileEntry entry : linker.files()) {
            ClassFile model = entry.classFile();
            for (ReferenceSite site : linker.file(entry).sites()) {
                // instructions included: new, anewarray, checkcast, instanceof and ldc name a class through their operand
                List<ConstantPoolItem> pool = model.getConstantPoolList();
                ConstantPoolItem item = site.index() >= 1 && site.index() <= pool.size() ? pool.get(site.index() - 1) : null;
                List<String> named = switch (site.kind()) {
                    case CLASS_INDEX -> item instanceof ClassInfo classInfo
                            ? arrayAware(text(pool, classInfo.getNameIndex())) : List.of();
                    case CLASS_NAME -> arrayAware(item instanceof Utf8Info utf8 ? utf8.getBytesStr() : null);
                    case DESCRIPTOR -> Descriptors.classNames(item instanceof Utf8Info utf8 ? utf8.getBytesStr() : "").orElse(List.of());
                    case SIGNATURE -> signatureNames(item instanceof Utf8Info utf8 ? utf8.getBytesStr() : "");
                    default -> List.of();
                };
                for (String name : named) {
                    if (expected.containsKey(name)) {
                        expected.get(name).add(site.location());
                    }
                }
            }
        }
        for (Map.Entry<String, Set<String>> mentions : expected.entrySet()) {
            List<String> found = new ArrayList<String>(new TreeSet<String>(addresses(linker.mentions(mentions.getKey()))));
            List<String> wanted = new ArrayList<String>(new TreeSet<String>(mentions.getValue()));
            if (!found.equals(wanted)) {
                Set<String> missing = new TreeSet<String>(wanted);
                missing.removeAll(found);
                Set<String> extra = new TreeSet<String>(found);
                extra.removeAll(wanted);
                Assert.fail("the mentions of " + mentions.getKey() + ": missing " + missing + ", extra " + extra);
            }
            Assert.assertFalse(wanted.isEmpty(), "the fixture names " + mentions.getKey());
        }
        Assert.assertTrue(linker.mentions(USE + "Nobody").isEmpty());
        Assert.assertTrue(linker.mentions("[Luse/Sub;").isEmpty(), "an array type is not a class");
        // deterministic order: the entries of the space, then the sites of a file
        List<ReferenceSite> sub = linker.mentions(USE + "Sub");
        List<Integer> entries = new ArrayList<Integer>();
        for (ReferenceSite site : sub) {
            entries.add(linker.files().indexOf(site.entry()));
        }
        List<Integer> sorted = new ArrayList<Integer>(entries);
        sorted.sort(null);
        Assert.assertEquals(entries, sorted);
    }

    private static List<String> arrayAware(String text) {
        if (text == null) {
            return List.of();
        }
        return text.startsWith("[") ? Descriptors.classNames(text).orElse(List.of()) : List.of(text);
    }

    /** The classes a signature names: its full binary names, and the outer classes its suffix forms name. */
    private static List<String> signatureNames(String signature) {
        Optional<List<String>> full = Signatures.classNames(signature);
        if (full.isEmpty()) {
            return List.of();
        }
        List<String> names = new ArrayList<String>(full.get());
        Signatures.rewrite(signature, name -> {
            if (!names.contains(name)) {
                names.add(name);
            }
            return name;
        });
        return names;
    }

    // ---- (b) uses of a method declared in an ancestor ----

    @Test
    public void testUsesOfAMethodDeclaredInAnAncestorGoesThroughTheDescendantAndTheSelection() {
        List<Usage> inherited = linker.uses(MemberKey.of(USE + "Base", "inherited", "()I"));
        Map<UsageKind, List<String>> byKind = byKind(inherited);
        // the three references: Sub.inherited in Sub, Base.inherited and Sub.inherited in Other
        Assert.assertEquals(byKind.get(UsageKind.RESOLUTION).size(), 3, String.valueOf(byKind));
        Assert.assertTrue(byKind.get(UsageKind.RESOLUTION).stream().anyMatch(location -> location.startsWith(where(USE + "Sub"))
                && location.endsWith(matchesPoolIndex(USE + "Sub", USE + "Sub", "inherited", "()I"))), String.valueOf(byKind));
        Assert.assertEquals(byKind.get(UsageKind.RESOLUTION).stream().filter(location -> location.startsWith(where(USE + "Other"))).count(), 2);
        // the invocation sites: call() in Sub, viaSub() and viaBase() in Other; viaBase runs on a Base and on a Sub
        Assert.assertEquals(byKind.get(UsageKind.SELECTION).size(), 4, String.valueOf(byKind));
        Map<String, List<String>> runtimes = new LinkedHashMap<String, List<String>>();
        for (Usage usage : inherited) {
            if (usage.kind() == UsageKind.SELECTION) {
                Assert.assertEquals(usage.member(), MemberKey.of(USE + "Base", "inherited", "()I").in(0));
                Assert.assertEquals(usage.view(), linker.views().get(0));
                Assert.assertTrue(usage.site().isInstruction());
                runtimes.computeIfAbsent(usage.runtimeClass(), key -> new ArrayList<String>()).add(usage.site().location());
            }
        }
        Assert.assertEquals(runtimes.keySet().stream().sorted().toList(), List.of(USE + "Base", USE + "Sub"));
        Assert.assertEquals(runtimes.get(USE + "Base").size(), 1, "viaBase: " + runtimes);
        Assert.assertEquals(runtimes.get(USE + "Sub").size(), 3, "call, viaBase and viaSub: " + runtimes);
        Assert.assertTrue(runtimes.get(USE + "Sub").stream().anyMatch(location -> location.contains("method #2 «call» () / attribute «Code» / code[1]")),
                String.valueOf(runtimes));
        Assert.assertTrue(runtimes.get(USE + "Base").get(0).contains("method #2 «viaBase» (Luse/Base;) / attribute «Code» / code[1]"),
                String.valueOf(runtimes));

        // a static method is invoked, not selected
        List<Usage> helper = linker.uses(MemberKey.of(USE + "Base", "helper", "()I"));
        Map<UsageKind, List<String>> helperKinds = byKind(helper);
        Assert.assertEquals(helperKinds.get(UsageKind.RESOLUTION).size(), 1);
        Assert.assertEquals(helperKinds.get(UsageKind.INVOCATION).size(), 1, String.valueOf(helperKinds));
        Assert.assertNull(helperKinds.get(UsageKind.SELECTION));
        Assert.assertTrue(helperKinds.get(UsageKind.INVOCATION).get(0).endsWith("method #3 «stat» () / attribute «Code» / code[0]"),
                helperKinds.get(UsageKind.INVOCATION).get(0));
        // the physical key of the base file names the same uses; the key of a field nobody references is unused
        Assert.assertEquals(locations(linker.uses(MemberKey.of(USE + "Base", "inherited", "()I").in(0))), locations(inherited));
        Assert.assertTrue(linker.uses(MemberKey.of(USE + "Annotated", "field", "I")).isEmpty(), "a field no code reads and no attribute names");
    }

    // ---- (c) annotation elements, EnclosingMethod, dynamic call sites ----

    @Test
    public void testAnAnnotationElementIsUsedWithItsOwner() {
        List<Usage> name = linker.uses(MemberKey.of(USE + "Marker", "name", "()Ljava/lang/String;"));
        Assert.assertEquals(name.stream().map(Usage::kind).distinct().toList(), List.of(UsageKind.ANNOTATION_ELEMENT));
        Assert.assertEquals(name.size(), 3, "the class, the field and the parameter: " + locations(name));
        for (Usage usage : name) {
            Assert.assertEquals(usage.member(), MemberKey.of(USE + "Marker", "name", "()Ljava/lang/String;").in(0));
            Assert.assertNull(usage.view(), "an annotation element is not tied to a view");
            Assert.assertEquals(usage.site().field(), "elementNameIndex");
        }
        Assert.assertTrue(locations(name).contains(where(USE + "Annotated") + " / class / attribute «RuntimeVisibleAnnotations»"
                + " / annotations[0] / element_value_pairs[0] «name»"), locations(name).toString());
        // the element of the nested annotation type is used where a nested annotation spells it: in the class and in the default
        List<Usage> nestedName = linker.uses(MemberKey.of(USE + "Nested", "name", "()Ljava/lang/String;"));
        Assert.assertEquals(new TreeSet<String>(locations(nestedName)), new TreeSet<String>(List.of(
                where(USE + "Annotated") + " / class / attribute «RuntimeVisibleAnnotations» / annotations[0]"
                        + " / element_value_pairs[3] «nested» / value / element_value_pairs[0] «name»",
                where(USE + "Marker") + " / method #4 «nested» () / attribute «AnnotationDefault» / default_value"
                        + " / element_value_pairs[0] «name»")), locations(nestedName).toString());
        Assert.assertEquals(linker.uses(MemberKey.of(USE + "Marker", "level", "()Luse/Level;")).size(), 1, "level = HIGH on the class");
        Assert.assertEquals(linker.uses(MemberKey.of(USE + "Marker", "type", "()Ljava/lang/Class;")).size(), 3);
        Assert.assertEquals(linker.uses(MemberKey.of(USE + "Nested", "type", "()Ljava/lang/Class;")).size(), 1);

        // an enum constant is named by the element of an annotation that takes it
        List<Usage> high = linker.uses(MemberKey.of(USE + "Level", "HIGH", "Luse/Level;"));
        // and the enumeration reads its own constants to build the array of them: that is a resolution of the field
        Assert.assertEquals(byKind(high).keySet().stream().sorted().toList(), List.of(UsageKind.RESOLUTION, UsageKind.ENUM_CONSTANT));
        Usage constant = high.stream().filter(usage -> usage.kind() == UsageKind.ENUM_CONSTANT).findFirst().orElseThrow();
        Assert.assertEquals(byKind(high).get(UsageKind.ENUM_CONSTANT).size(), 1, locations(high).toString());
        Assert.assertEquals(constant.site().field(), "constNameIndex");
        Assert.assertEquals(constant.member(), MemberKey.of(USE + "Level", "HIGH", "Luse/Level;").in(0));
        Assert.assertNull(constant.view());
        // LOW is the default of the element, written in the AnnotationDefault of the annotation type
        List<Usage> low = linker.uses(MemberKey.of(USE + "Level", "LOW", "Luse/Level;")).stream()
                .filter(usage -> usage.kind() == UsageKind.ENUM_CONSTANT).toList();
        Assert.assertEquals(locations(low), List.of(where(USE + "Marker")
                + " / method #2 «level» () / attribute «AnnotationDefault» / default_value"), locations(low).toString());
    }

    @Test
    public void testAnEnclosingMethodIsAUseOfTheMethodItNames() {
        List<Usage> make = linker.uses(MemberKey.of(USE + "Enclosed", "make", "()Ljava/lang/Object;"));
        Assert.assertEquals(make.size(), 1, locations(make).toString());
        Assert.assertEquals(make.get(0).kind(), UsageKind.ENCLOSING_METHOD);
        Assert.assertEquals(make.get(0).site().field(), "methodIndex");
        Assert.assertTrue(make.get(0).site().location().startsWith(where(USE + "Enclosed$1Local") + " / class / attribute «EnclosingMethod»"),
                make.get(0).site().location());
        Assert.assertNull(make.get(0).view());
    }

    @Test
    public void testADynamicCallSiteIsNotAUseOfTheMethodThatSharesItsNameAndType() throws Exception {
        ClassSpace site = spaceOf(SharedPoolFixtures.nameAndTypeOfMemberAndCallSite());
        Linker siteLinker = site.linker();
        List<Usage> uses = siteLinker.uses(MemberKey.of(SharedPoolFixtures.NAME_AND_TYPE_CLASS, "m", "()Lpkg/Site$F;"));
        Map<UsageKind, List<String>> kinds = byKind(uses);
        Assert.assertEquals(kinds.get(UsageKind.RESOLUTION).size(), 1, "the method reference of make(): " + kinds);
        Assert.assertEquals(kinds.get(UsageKind.INVOCATION).size(), 1, "invokestatic m in make()");
        Assert.assertEquals(kinds.get(UsageKind.SELECTION), null);
        // the call site names the same NameAndType: it is a consumer of the entry and no use of the method
        ClassFileEntry entry = site.node(SharedPoolFixtures.NAME_AND_TYPE_CLASS).base().orElseThrow();
        ClassFile model = entry.classFile();
        int sharedIndex = -1;
        for (int i = 0; i < model.getConstantPoolList().size(); i++) {
            if (model.getConstantPoolList().get(i) instanceof annotate4j.classfile.structure.constantpool.InvokeDynamicInfo callSite) {
                sharedIndex = callSite.getNameAndTypeIndex() & 0xFFFF;
            }
        }
        List<ReferenceSite> consumers = siteLinker.file(entry).nameAndTypeConsumers(sharedIndex);
        Assert.assertEquals(consumers.size(), 2, "the method reference and the call site share the entry");
        for (ReferenceSite consumer : consumers) {
            boolean aUse = uses.stream().anyMatch(usage -> usage.site().equals(consumer));
            Assert.assertEquals(aUse, consumer.owner() instanceof annotate4j.classfile.structure.constantpool.CommonRefInfo,
                    "a member reference is a use of the method, a call site is not: " + consumer.location());
        }
        Assert.assertTrue(siteLinker.uses(MemberKey.of(USE + "Nobody", "m", "()V")).isEmpty());
    }

    // ---- (g) the snapshot ----

    @Test
    public void testTheSnapshotHoldsPhysicalKeysWithTheVersionOfTheFileAndAddresses() throws Exception {
        // a base file only caller and a class with a file for the version 17
        Path base = ClassFileFixtures.compileDirectory(sources("B", "public class B {\n    public static int foo() {\n        return 1;\n    }\n}\n",
                "D", "public class D {\n    public static int call() {\n        return B.foo();\n    }\n}\n"), "--release", "8");
        Path seventeen = ClassFileFixtures.compileDirectory(sources("B", "public class B {\n    public static int foo() {\n        return 17;\n    }\n}\n"), "--release", "17");
        Path jar = JarFixtures.jar().add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Multi-Release: true")))
                .addAll(JarFixtures.classFiles(base))
                .add(JarFixtures.file("META-INF/versions/17/use/B.class", Files.readAllBytes(seventeen.resolve("use/B.class"))))
                .writeTo(Files.createTempDirectory("snapshot"));
        ClassSpace multiRelease = ClassSpace.load(jar);
        Linker views = multiRelease.linker();
        LinkSnapshot snapshot = views.snapshot();
        Assert.assertEquals(snapshot.versionStamp(), multiRelease.versionStamp());
        Assert.assertEquals(views.snapshot(), snapshot, "deterministic: the same snapshot twice");

        // the one reference of D, resolved in every view that selects D
        // the references of D: its constructor names Object, and call() names B.foo — in both views
        List<ResolutionState> foo = snapshot.resolutions().stream()
                .filter(state -> state.owner().equals(USE + "B") && state.site().entry().equals("use/D@base")).toList();
        Assert.assertEquals(foo.stream().map(ResolutionState::runtime).toList(), List.of(0, 17));
        Assert.assertEquals(foo.get(0).targets(), List.of(MemberKey.of(USE + "B", "foo", "()I").in(0)));
        Assert.assertEquals(foo.get(1).targets(), List.of(MemberKey.of(USE + "B", "foo", "()I").in(17)), "the identity of the file of the version 17");
        Assert.assertEquals(foo.get(0).status(), Resolution.Status.RESOLVED);
        // the address of each use is known through the linker, and it is deterministic
        String address = views.address(foo.get(1).site());
        Assert.assertTrue(address.startsWith("use/D@base (" + jar + "!use/D.class) / constant_pool #"), address);
        Assert.assertEquals(views.address(foo.get(1).site()), address);
        Assert.assertEquals(views.address(foo.get(0).site()), address, "the same reference in the base view");

        // the uses in the snapshot are the uses of the index, with the same keys and addresses
        List<UsageState> inherited = linker.snapshot().usages().stream()
                .filter(state -> state.member().equals(MemberKey.of(USE + "Base", "inherited", "()I").in(0))).toList();
        List<Usage> uses = linker.uses(MemberKey.of(USE + "Base", "inherited", "()I"));
        Assert.assertEquals(inherited.size(), uses.size());
        for (int i = 0; i < uses.size(); i++) {
            Assert.assertEquals(inherited.get(i).kind(), uses.get(i).kind());
            Assert.assertEquals(inherited.get(i).member(), uses.get(i).member());
            Assert.assertEquals(linker.address(inherited.get(i).site()), uses.get(i).site().location());
            Assert.assertEquals(inherited.get(i).runtime(), uses.get(i).view() == null ? -1 : uses.get(i).view().runtimeVersion());
            Assert.assertEquals(inherited.get(i).runtimeClass(), uses.get(i).runtimeClass());
        }
        // sorted: by the file in the space, the view, the site and the kind
        List<UsageState> all = linker.snapshot().usages();
        List<UsageState> sorted = new ArrayList<UsageState>(all);
        sorted.sort(UsageState::compareTo);
        Assert.assertEquals(all, sorted);

        // the snapshot an edit plan expects after a renaming: the classes and the members mapped, the rest the same
        UnaryOperator<String> classes = name -> name.equals(USE + "B") ? USE + "X" : name;
        LinkSnapshot renamed = snapshot.renamed(classes, key -> MemberKey.of(classes.apply(key.owner()), key.name() + "2", key.descriptor())
                .in(key.entryVersion() >= 0 ? key.entryVersion() : MemberKey.LOGICAL));
        List<ResolutionState> renamedFoo = renamed.resolutions().stream()
                .filter(state -> state.owner().equals(USE + "X") && state.site().entry().equals("use/D@base")).toList();
        Assert.assertEquals(renamedFoo.get(1).targets(), List.of(MemberKey.of(USE + "X", "foo2", "()I").in(17)));
        Assert.assertEquals(renamedFoo.get(1).owner(), USE + "X");
        Assert.assertEquals(renamedFoo.get(1).name(), "foo2", "the reference is mapped as a member too");
        Assert.assertEquals(renamedFoo.get(1).site().entry(), "use/D@base", "the caller is not renamed");
        Assert.assertEquals(renamedFoo.get(1).site().entry(), "use/D@base");
        Assert.assertEquals(renamed.resolutions().size(), snapshot.resolutions().size());
        Assert.assertEquals(snapshot.renamed(name -> name, UnaryOperator.identity()), snapshot, "the identity maps give the snapshot back");
    }

    // ---- (d) a file with a code[] the model can not decode ----

    @Test
    public void testAFileWithACodeArrayTheModelCanNotDecodeIsOpaque() throws Exception {
        // the invokevirtual of call() in Sub is patched to an undefined opcode in the bytes of the file
        Path classes = ClassFileFixtures.compileDirectory(SOURCES, "--release", "11");
        byte[] bytes = Files.readAllBytes(classes.resolve("use/Sub.class"));
        ClassFile original = ClassFileFixtures.load(bytes);
        CodeAttribute call = code(original, "call");
        byte[] code = call.getCode();
        byte[] patched = bytes.clone();
        int found = -1;
        for (int i = 0; i + code.length <= bytes.length && found < 0; i++) {
            found = java.util.Arrays.equals(bytes, i, i + code.length, code, 0, code.length) ? i : -1;
        }
        Assert.assertTrue(found >= 0, "the code[] of call() is in the bytes of the file");
        Assert.assertEquals(patched[found + 1], (byte) 0xB6, "the second instruction is the invokevirtual");
        patched[found + 1] = (byte) 0xCB;
        Path directory = Files.createTempDirectory("opaque");
        try (var files = Files.walk(classes)) {
            for (Path file : files.toList()) {
                Path copy = directory.resolve(classes.relativize(file));
                if (Files.isDirectory(file)) {
                    Files.createDirectories(copy);
                } else {
                    Files.copy(file, copy);
                }
            }
        }
        Files.write(directory.resolve("use/Sub.class"), patched);
        ClassSpace opaqueSpace = ClassSpace.load(directory);
        Linker opaque = opaqueSpace.linker();
        ClassFileEntry sub = opaqueSpace.node(USE + "Sub").base().orElseThrow();
        Assert.assertNotNull(code(sub.classFile(), "call").getOperationListError(), "the precondition: the code of call() can not be decoded");
        Assert.assertNotNull(code(sub.classFile(), "stat").getOperationList(), "stat() is still decoded: the file is opaque as a whole all the same");

        // the uses of its references have an unknown kind, at the address of the entry of the pool: the instruction sites
        // of the file are not known
        List<Usage> inherited = opaque.uses(MemberKey.of(USE + "Base", "inherited", "()I"));
        Map<UsageKind, List<String>> kinds = byKind(inherited);
        Assert.assertEquals(kinds.get(UsageKind.UNKNOWN).size(), 1, String.valueOf(kinds));
        Assert.assertTrue(kinds.get(UsageKind.UNKNOWN).get(0).endsWith(matchesPoolIndex(USE + "Sub", USE + "Sub", "inherited", "()I")));
        Assert.assertEquals(kinds.get(UsageKind.RESOLUTION).size(), 3, "the entries of the pool still resolve");
        Assert.assertEquals(kinds.get(UsageKind.SELECTION).size(), 3, "call() in Sub contributes no selection: the code is opaque");
        Assert.assertTrue(kinds.get(UsageKind.UNKNOWN).get(0).startsWith(where(sub)), String.valueOf(kinds));

        // the file says so, with the address of the method
        List<RenameProblem> problems = opaque.problems(sub);
        Assert.assertEquals(problems.size(), 1, String.valueOf(problems));
        Assert.assertEquals(problems.get(0).code(), RenameProblem.UNPARSABLE_CODE);
        Assert.assertEquals(problems.get(0).severity(), RenameProblem.Severity.ERROR);
        Assert.assertEquals(problems.get(0).location(), where(sub) + " / method #2 «call» ()");
        Assert.assertTrue(problems.get(0).message().contains("code[]"), problems.get(0).message());
        Assert.assertEquals(opaque.problems(opaqueSpace.node(USE + "Base").base().orElseThrow()), List.of());
        // the mentions of the class are not affected: the structures of the file are read all the same
        Assert.assertFalse(opaque.mentions(USE + "Base").isEmpty());
    }

    // ---- the fixtures and the helpers ----

    private static ClassSpace spaceOf(byte[] classFile) throws Exception {
        Path jar = JarFixtures.jar().add(JarFixtures.file("fixture/Fixture.class", classFile)).writeTo(Files.createTempDirectory("uses"));
        return ClassSpace.load(jar);
    }

    private static Map<String, String> sources(String... namesAndSources) {
        Map<String, String> sources = new LinkedHashMap<String, String>();
        for (int i = 0; i < namesAndSources.length; i += 2) {
            sources.put(USE + namesAndSources[i] + ".java", "package use;\n\n" + namesAndSources[i + 1]);
        }
        return sources;
    }

    private static ClassFileEntry entry(String name) {
        return linker.space().node(name).base().orElseThrow();
    }

    private static String where(String name) {
        return ReferenceSite.where(entry(name));
    }

    private static String where(ClassFileEntry entry) {
        return ReferenceSite.where(entry);
    }

    private static String text(List<ConstantPoolItem> pool, short index) {
        return pool.get((index & 0xFFFF) - 1) instanceof Utf8Info utf8 ? utf8.getBytesStr() : null;
    }

    private static CodeAttribute code(ClassFile model, String name) {
        for (annotate4j.classfile.structure.Method method : model.getMethodList()) {
            if (text(model.getConstantPoolList(), method.getNameIndex()).equals(name)) {
                for (annotate4j.classfile.structure.attribute.Attribute attribute : method.getAttributeList()) {
                    if (attribute instanceof CodeAttribute code) {
                        return code;
                    }
                }
            }
        }
        throw new AssertionError("no code for " + name);
    }

    private static List<String> locations(List<Usage> uses) {
        List<String> locations = new ArrayList<String>();
        for (Usage usage : uses) {
            locations.add(usage.location());
        }
        return locations;
    }

    private static List<String> addresses(List<ReferenceSite> sites) {
        List<String> addresses = new ArrayList<String>();
        for (ReferenceSite site : sites) {
            addresses.add(site.location());
        }
        return addresses;
    }

    private static Map<UsageKind, List<String>> byKind(List<Usage> uses) {
        Map<UsageKind, List<String>> byKind = new LinkedHashMap<UsageKind, List<String>>();
        for (Usage usage : uses) {
            byKind.computeIfAbsent(usage.kind(), kind -> new ArrayList<String>()).add(usage.location());
        }
        return byKind;
    }

    /** The end of the address of the {@code name_and_type_index} site of the reference of a file: {@code " / constant_pool #<i>n</i>"}. */
    private static String matchesPoolIndex(String file, String owner, String name, String descriptor) {
        ClassFileEntry entry = entry(file);
        ClassFile model = entry.classFile();
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof annotate4j.classfile.structure.constantpool.CommonRefInfo reference) {
                ClassInfo ownerInfo = (ClassInfo) pool.get((reference.getClassIndex() & 0xFFFF) - 1);
                annotate4j.classfile.structure.constantpool.NameAndTypeInfo member =
                        (annotate4j.classfile.structure.constantpool.NameAndTypeInfo) pool.get((reference.getNameAndTypeIndex() & 0xFFFF) - 1);
                if (owner.equals(text(pool, ownerInfo.getNameIndex())) && name.equals(text(pool, member.getNameIndex()))
                        && descriptor.equals(text(pool, member.getDescriptorIndex()))) {
                    return " / constant_pool #" + (i + 1);
                }
            }
        }
        throw new AssertionError("no reference " + owner + "." + name + descriptor);
    }
}
