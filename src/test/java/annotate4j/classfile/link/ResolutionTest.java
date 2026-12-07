package annotate4j.classfile.link;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.Operation;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The lookup of a member reference by the JVM specification, section 5.4.3, and the
 * selection of a method for an invocation, section 5.4.6 (plan task 3.4, items (d), (e)
 * and (g); plan task 3.3, item (g)). The classes outside the space are a deterministic
 * provider, so that the answers do not depend on the JDK.
 * <ul>
 * <li>selection: {@code C extends Base implements I} — {@code invokeinterface I.m}
 *     resolves to the default {@code I.m} and selects {@code Base.m} on a {@code C};
 *     unrelated interfaces give a candidate set — two abstract methods, or two defaults
 *     the compiler refuses to put in one class, so that class is built through the model —
 *     and a default next to an abstract method selects the default;</li>
 * <li>the rules of the interface method lookup: a private or a static method of a
 *     superinterface is not found; a public non-static method of {@code Object} is the
 *     fallback, a protected one is not; a signature-polymorphic method is found under any
 *     descriptor; a method reference to an interface and an interface method reference to
 *     a class are unresolved;</li>
 * <li>a field is looked up in the superinterfaces before the superclass; a reference to
 *     an array type resolves through {@code Object}; an internal class that extends
 *     {@code ArrayList} finds a method of the JDK in the ancestor that declares it
 *     (plan task 3.3, item (g)); nothing throws on a reference that leads nowhere.</li>
 * </ul>
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ResolutionTest {

    private static final String RES = "res/";

    /** The interfaces and classes of the selection and the candidate rules; the release 11 lets an interface have a private method. */
    private static final Map<String, String> SOURCES = sources(
            "I", "public interface I {\n    default int m() {\n        return 1;\n    }\n}\n",
            "Base", "public class Base {\n    public int m() {\n        return 2;\n    }\n}\n",
            "C", "public class C extends Base implements I {\n}\n",
            "OnlyI", "public class OnlyI implements I {\n}\n",
            "J", "public interface J {\n    int m();\n}\n",
            "K", "public interface K {\n    int m();\n}\n",
            "JD", "public interface JD {\n    default int m() {\n        return 3;\n    }\n}\n",
            "KD", "public interface KD {\n    default int m() {\n        return 4;\n    }\n}\n",
            "DL", "public interface DL {\n    default int m() {\n        return 5;\n    }\n}\n",
            "DJ", "public interface DJ extends DL {\n    @Override\n    default int m() {\n        return 6;\n    }\n}\n",
            "DK", "public interface DK extends DL {\n}\n",
            "MostSpecific", "public final class MostSpecific implements DJ, DK {\n}\n",
            "Ambiguous", "public abstract class Ambiguous implements J, K {\n}\n",
            "Jf", "public interface Jf {\n    int F = 1;\n}\n",
            "BaseF", "public class BaseF {\n    public int F = 2;\n}\n",
            "Fc", "public class Fc extends BaseF {\n}\n",
            "PS", "public interface PS {\n    default int ps() {\n        return helper();\n    }\n\n"
                    + "    private int helper() {\n        return 1;\n    }\n\n    static int statich() {\n        return 2;\n    }\n}\n",
            "PSChild", "public interface PSChild extends PS {\n}\n",
            "Sub", "public class Sub extends java.util.ArrayList<String> {\n}\n",
            "MyList", "public abstract class MyList extends java.util.AbstractList<String> {\n}\n",
            "Sized", "public interface Sized {\n    int size();\n}\n",
            "OutsideFirst", "public class OutsideFirst extends java.util.ArrayList<String> implements Sized {\n}\n",
            "Caller", """
                    public class Caller {
                        static int throughC(C c) {
                            return c.m();
                        }

                        static int throughI(I i) {
                            return i.m();
                        }

                        static int throughAmbiguous(Ambiguous a) {
                            return a.m();
                        }

                        static int throughMost(MostSpecific most) {
                            return most.m();
                        }

                        static String text(Sub sub) {
                            return sub.toString();
                        }

                        static boolean same(MyList list, Object other) {
                            return list.equals(other);
                        }

                        static int[] copy(int[] values) {
                            return values.clone();
                        }

                        static void ignore(int value) {
                            int result = 0;
                            try {
                                result = 1 / value;
                            } catch (RuntimeException e) {
                                result = 1;
                            } catch (Throwable t) {
                                result = 2;
                            } finally {
                                result += 0;
                            }
                        }
                    }
                    """);

    private static ClassSpace space;
    private static Linker linker;
    private static RuntimeView base;

    @BeforeClass
    public void buildTheFixture() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(SOURCES, "--release", "11");
        space = new ClassSpace();
        for (String type : SOURCES.keySet()) {
            space.addClass(type.substring(0, type.length() - ".java".length()),
                    ClassFileFixtures.load(Files.readAllBytes(classes.resolve(type.replace(".java", ".class")))));
        }
        // two classes no compiler writes: unrelated defaults, and a default next to an abstract method; and a class
        // that implements an interface declaring a field its superclass declares too
        // both extend Object: OnlyI is the template, C would bring Base and its m along
        space.addClass(RES + "TwoDefaults", withInterfaces(ClassFileFixtures.load(Files.readAllBytes(classes.resolve("res/OnlyI.class"))),
                RES + "TwoDefaults", RES + "JD", RES + "KD"));
        space.addClass(RES + "DefaultAndAbstract",
                withInterfaces(ClassFileFixtures.load(Files.readAllBytes(classes.resolve("res/OnlyI.class"))), RES + "DefaultAndAbstract",
                        RES + "JD", RES + "K"));
        space.addClass(RES + "Fc2", withInterfaces(ClassFileFixtures.load(Files.readAllBytes(classes.resolve("res/Fc.class"))),
                RES + "Fc2", RES + "Jf"));
        // a class of the space whose superclass nobody knows: a lookup that reaches the superclass can not go on
        ClassFile intoUnknown = withInterfaces(ClassFileFixtures.load(Files.readAllBytes(classes.resolve("res/OnlyI.class"))),
                RES + "IntoUnknown");
        intoUnknown.setSuperClassIndex((short) classEntry(intoUnknown.getConstantPoolList(), "no/such/Super"));
        space.addClass(RES + "IntoUnknown", intoUnknown);
        // and one that implements an interface nobody knows: the superinterfaces of a class are searched after its chain
        space.addClass(RES + "ImplementsUnknown", withInterfaces(ClassFileFixtures.load(Files.readAllBytes(classes.resolve("res/OnlyI.class"))),
                RES + "ImplementsUnknown", "no/such/Face"));
        space.addClass("sample/Sample", ClassFileFixtures.load(references()));
        linker = new Linker(space, externals());
        base = linker.views().get(0);
    }

    /** The classes outside the space the fixture needs: Object with the members the rules distinguish, and MethodHandle. */
    private static FixedExternals externals() {
        int publicFinal = AccessFlags.PUBLIC | AccessFlags.FINAL;
        int publicStatic = AccessFlags.PUBLIC | AccessFlags.STATIC;
        ExternalClass object = ExternalClass.builder("java/lang/Object").flags(AccessFlags.PUBLIC)
                .method("<init>", "()V", AccessFlags.PUBLIC)
                .method("equals", "(Ljava/lang/Object;)Z", AccessFlags.PUBLIC)
                .method("toString", "()Ljava/lang/String;", AccessFlags.PUBLIC)
                .method("hashCode", "()I", publicFinal | AccessFlags.NATIVE)
                .method("getClass", "()Ljava/lang/Class;", publicFinal | AccessFlags.NATIVE)
                .method("clone", "()Ljava/lang/Object;", AccessFlags.PROTECTED | AccessFlags.NATIVE)
                .method("finalize", "()V", AccessFlags.PROTECTED)
                .method("notify", "()V", publicFinal | AccessFlags.NATIVE)
                .method("notifyAll", "()V", publicFinal | AccessFlags.NATIVE)
                .method("wait", "()V", publicFinal)
                .method("wait", "(J)V", publicFinal)
                .method("registerNatives", "()V", AccessFlags.PRIVATE | AccessFlags.STATIC).build();
        ExternalClass methodHandle = ExternalClass.builder("java/lang/invoke/MethodHandle").flags(AccessFlags.PUBLIC | AccessFlags.ABSTRACT)
                .superclass("java/lang/Object").method("asType", "(Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;", AccessFlags.PUBLIC | AccessFlags.FINAL)
                .polymorphic("invokeExact", "([Ljava/lang/Object;)Ljava/lang/Object;", publicFinal | AccessFlags.NATIVE | AccessFlags.VARARGS)
                .polymorphic("invoke", "([Ljava/lang/Object;)Ljava/lang/Object;", publicFinal | AccessFlags.NATIVE | AccessFlags.VARARGS).build();
        ExternalClass arrayList = ExternalClass.builder("java/util/ArrayList").flags(AccessFlags.PUBLIC).superclass("java/util/AbstractList")
                .method("size", "()I", AccessFlags.PUBLIC).build();
        ExternalClass abstractList = ExternalClass.builder("java/util/AbstractList").flags(AccessFlags.PUBLIC | AccessFlags.ABSTRACT)
                .superclass("java/util/AbstractCollection").method("equals", "(Ljava/lang/Object;)Z", AccessFlags.PUBLIC).build();
        ExternalClass abstractCollection = ExternalClass.builder("java/util/AbstractCollection").flags(AccessFlags.PUBLIC | AccessFlags.ABSTRACT)
                .superclass("java/lang/Object").method("toString", "()Ljava/lang/String;", AccessFlags.PUBLIC)
                .method("isEmpty", "()Z", AccessFlags.PUBLIC).build();
        return FixedExternals.of(object, methodHandle, arrayList, abstractList, abstractCollection);
    }

    // ---- selection, section 5.4.6 ----

    @Test
    public void testTheClassChainIsSelectedBeforeADefaultMethod() {
        // C extends Base implements I: the reference to the default I.m resolves to I.m, a C selects Base.m
        Invocation call = invocation("res/Caller", "invokeinterface", RES + "I", "m", "()I");
        Assert.assertEquals(resolution(call).targets(), List.of(MemberKey.of(RES + "I", "m", "()I").in(0)));
        Assert.assertEquals(resolution(call).origin(), Resolution.Origin.DECLARED_IN_OWNER);
        Selection selection = linker.selection(base, call.site());
        Assert.assertEquals(selected(selection), Map.of(RES + "C", List.of(RES + "Base@base#m:()I"), RES + "OnlyI", List.of(RES + "I@base#m:()I")));
        Assert.assertTrue(selection.externalPossible(), "an interface can have implementors outside the space");
        Assert.assertSame(selection.resolution(), resolution(call));
        // the reference through C resolves to Base.m and selects it on a C
        Invocation throughC = invocation("res/Caller", "invokevirtual", RES + "C", "m", "()I");
        Assert.assertEquals(resolution(throughC).targets(), targets(RES + "Base@base#m:()I"));
        Assert.assertEquals(resolution(throughC).origin(), Resolution.Origin.DECLARED_IN_ANCESTOR);
        Assert.assertEquals(selected(linker.selection(base, throughC.site())), Map.of(RES + "C", List.of(RES + "Base@base#m:()I")));
        Assert.assertTrue(linker.selection(base, throughC.site()).externalPossible(), "a class that is not final can have subclasses outside the space");
        Invocation most = invocation("res/Caller", "invokevirtual", RES + "MostSpecific", "m", "()I");
        Assert.assertFalse(linker.selection(base, most.site()).externalPossible(), "a final class has no subclass outside the space");
    }

    @Test
    public void testUnrelatedInterfacesGiveACandidateSetAndNoSelection() {
        // two abstract methods of unrelated interfaces: the specification lets a machine choose arbitrarily — the linker keeps both
        Invocation call = invocation("res/Caller", "invokevirtual", RES + "Ambiguous", "m", "()I");
        Resolution resolution = resolution(call);
        Assert.assertEquals(resolution.status(), Resolution.Status.CANDIDATES);
        Assert.assertEquals(resolution.targets(), targets(RES + "J@base#m:()I", RES + "K@base#m:()I"));
        Assert.assertEquals(resolution.origin(), Resolution.Origin.DECLARED_IN_ANCESTOR);
        // on a runtime class that declares nothing, no method is selected: the abstract method is not implemented
        Selection selection = linker.selection(base, call.site());
        Assert.assertEquals(selected(selection), Map.of(RES + "Ambiguous", List.of()));
        // two unrelated defaults, in a class built through the model: two candidates, and two methods that could be selected
        Invocation twoDefaults = invocation("sample/Sample", "invokevirtual", RES + "TwoDefaults", "m", "()I");
        Resolution bothDefaults = resolution(twoDefaults);
        Assert.assertEquals(bothDefaults.status(), Resolution.Status.CANDIDATES);
        Assert.assertEquals(bothDefaults.targets(), targets(RES + "JD@base#m:()I", RES + "KD@base#m:()I"));
        Assert.assertEquals(selected(linker.selection(base, twoDefaults.site())),
                Map.of(RES + "TwoDefaults", List.of(RES + "JD@base#m:()I", RES + "KD@base#m:()I")));
    }

    @Test
    public void testADefaultMethodNextToAnAbstractMethodSelectsTheDefaultAndAMoreSpecificDefaultWins() {
        Invocation call = invocation("sample/Sample", "invokevirtual", RES + "DefaultAndAbstract", "m", "()I");
        Assert.assertEquals(resolution(call).status(), Resolution.Status.RESOLVED);
        Assert.assertEquals(resolution(call).targets(), targets(RES + "JD@base#m:()I"));
        Assert.assertEquals(selected(linker.selection(base, call.site())), Map.of(RES + "DefaultAndAbstract", List.of(RES + "JD@base#m:()I")));
        // DJ extends DL: DJ.m is more specific than DL.m, so it is the one maximally-specific non-abstract method
        Invocation most = invocation("res/Caller", "invokevirtual", RES + "MostSpecific", "m", "()I");
        Assert.assertEquals(resolution(most).targets(), targets(RES + "DJ@base#m:()I"));
        Assert.assertEquals(selected(linker.selection(base, most.site())), Map.of(RES + "MostSpecific", List.of(RES + "DJ@base#m:()I")));
    }

    // ---- the rules of the lookup, section 5.4.3 ----

    @Test
    public void testAnInterfaceMethodIgnoresThePrivateAndStaticMethodsOfASuperinterface() {
        // section 5.4.3.4: a private or static method of a superinterface is not inherited
        Assert.assertEquals(reference(RES + "PSChild", "helper", "()I", RefKind.INTERFACE_METHOD).status(), Resolution.Status.UNRESOLVED);
        Assert.assertEquals(reference(RES + "PSChild", "statich", "()I", RefKind.INTERFACE_METHOD).status(), Resolution.Status.UNRESOLVED);
        // the method of PS itself is found through its child
        Assert.assertEquals(reference(RES + "PSChild", "ps", "()I", RefKind.INTERFACE_METHOD).targets(), targets(RES + "PS@base#ps:()I"));
        Assert.assertEquals(reference(RES + "PSChild", "ps", "()I", RefKind.INTERFACE_METHOD).origin(), Resolution.Origin.DECLARED_IN_ANCESTOR);
    }

    @Test
    public void testAPublicNonStaticMethodOfObjectIsTheFallbackOfAnInterfaceMethodAndAProtectedOneIsNot() {
        Resolution toString = reference(RES + "PSChild", "toString", "()Ljava/lang/String;", RefKind.INTERFACE_METHOD);
        Assert.assertEquals(toString.status(), Resolution.Status.RESOLVED);
        Assert.assertEquals(toString.targets(), List.of(MemberKey.of("java/lang/Object", "toString", "()Ljava/lang/String;")));
        Assert.assertEquals(toString.origin(), Resolution.Origin.EXTERNAL_ANCESTOR);
        // clone is protected: the rule asks for ACC_PUBLIC
        Assert.assertEquals(reference(RES + "PSChild", "clone", "()Ljava/lang/Object;", RefKind.INTERFACE_METHOD).status(),
                Resolution.Status.UNRESOLVED);
        // a private static method of Object is not a fallback either
        Assert.assertEquals(reference(RES + "PSChild", "registerNatives", "()V", RefKind.INTERFACE_METHOD).status(),
                Resolution.Status.UNRESOLVED);
        // the letter of the rule: public and not static, final or not
        Assert.assertEquals(reference(RES + "PSChild", "wait", "()V", RefKind.INTERFACE_METHOD).targets(),
                List.of(MemberKey.of("java/lang/Object", "wait", "()V")));
        Assert.assertEquals(reference(RES + "PSChild", "wait", "(J)V", RefKind.INTERFACE_METHOD).targets(),
                List.of(MemberKey.of("java/lang/Object", "wait", "(J)V")));
    }

    @Test
    public void testAMethodReferenceToAnInterfaceAndAnInterfaceMethodReferenceToAClassAreUnresolved() {
        Resolution toInterface = reference(RES + "I", "m", "()I", RefKind.METHOD);
        Assert.assertEquals(toInterface.status(), Resolution.Status.UNRESOLVED);
        Assert.assertTrue(toInterface.reason().contains("interface"), toInterface.reason());
        // the origin is a property of the reference: the interface declares the member, whatever the rule says
        Assert.assertEquals(toInterface.origin(), Resolution.Origin.DECLARED_IN_OWNER);
        // the origin is a property of the reference, not of the order of the lookup: size() is declared by ArrayList,
        // outside the space, and by the interface Sized, inside it; the rules find the superclass method first, and the
        // reference still names a member the space declares — the case that told the audit and the rules apart in guava
        Resolution bothSides = reference(RES + "OutsideFirst", "size", "()I", RefKind.METHOD);
        Assert.assertEquals(bothSides.targets(), List.of(MemberKey.of("java/util/ArrayList", "size", "()I")));
        Assert.assertEquals(bothSides.origin(), Resolution.Origin.DECLARED_IN_ANCESTOR);
        // and nothing resolves a method nobody declares
        Resolution nothing = reference(RES + "C", "nothing", "()V", RefKind.METHOD);
        Assert.assertEquals(nothing.status(), Resolution.Status.UNRESOLVED);
        Assert.assertTrue(nothing.reason().contains("nothing") || nothing.reason().contains("no class"), nothing.reason());
        Assert.assertTrue(nothing.targets().isEmpty());
    }

    @Test
    public void testASignaturePolymorphicMethodIsFoundUnderAnyDescriptor() {
        // section 5.4.3.3: when C declares exactly one method of the name and it is signature polymorphic, the lookup succeeds
        Resolution exact = reference("java/lang/invoke/MethodHandle", "invokeExact", "(ILjava/lang/String;)Ljava/lang/Object;", RefKind.METHOD);
        Assert.assertEquals(exact.status(), Resolution.Status.RESOLVED);
        Assert.assertEquals(exact.targets(),
                List.of(MemberKey.of("java/lang/invoke/MethodHandle", "invokeExact", "([Ljava/lang/Object;)Ljava/lang/Object;")));
        Assert.assertEquals(exact.origin(), Resolution.Origin.EXTERNAL_OWNER);
        Resolution invoke = reference("java/lang/invoke/MethodHandle", "invoke", "()V", RefKind.METHOD);
        Assert.assertEquals(invoke.targets(), List.of(MemberKey.of("java/lang/invoke/MethodHandle", "invoke", "([Ljava/lang/Object;)Ljava/lang/Object;")));
        // an ordinary method of the same class is found by its descriptor only
        Assert.assertEquals(reference("java/lang/invoke/MethodHandle", "asType", "()V", RefKind.METHOD).status(), Resolution.Status.UNRESOLVED);
    }

    @Test
    public void testAFieldIsLookedUpInTheSuperinterfacesBeforeTheSuperclass() {
        // section 5.4.3.2: C, then its direct superinterfaces, then its superclass
        Resolution field = reference(RES + "Fc2", "F", "I", RefKind.FIELD);
        Assert.assertEquals(field.targets(), targets(RES + "Jf@base#F:I"));
        Assert.assertEquals(field.origin(), Resolution.Origin.DECLARED_IN_ANCESTOR);
        Assert.assertEquals(reference(RES + "Fc", "F", "I", RefKind.FIELD).targets(), targets(RES + "BaseF@base#F:I"));
        Assert.assertEquals(reference(RES + "BaseF", "F", "I", RefKind.FIELD).origin(), Resolution.Origin.DECLARED_IN_OWNER);
    }

    @Test
    public void testAnInternalClassFindsAMethodOfTheJdkInTheAncestorThatDeclaresIt() {
        // plan task 3.3, item (g): MyList extends AbstractList, whose equals an internal subclass refers to
        Invocation equals = invocation("res/Caller", "invokevirtual", RES + "MyList", "equals", "(Ljava/lang/Object;)Z");
        Resolution inAbstractList = resolution(equals);
        Assert.assertEquals(inAbstractList.status(), Resolution.Status.RESOLVED);
        Assert.assertEquals(inAbstractList.targets(), List.of(MemberKey.of("java/util/AbstractList", "equals", "(Ljava/lang/Object;)Z")));
        Assert.assertEquals(inAbstractList.origin(), Resolution.Origin.EXTERNAL_ANCESTOR);
        // two external levels: Sub extends ArrayList, and toString is declared by AbstractCollection, two levels up
        Invocation call = invocation("res/Caller", "invokevirtual", RES + "Sub", "toString", "()Ljava/lang/String;");
        Resolution resolution = resolution(call);
        Assert.assertEquals(resolution.status(), Resolution.Status.RESOLVED);
        Assert.assertEquals(resolution.targets(), List.of(MemberKey.of("java/util/AbstractCollection", "toString", "()Ljava/lang/String;")));
        Assert.assertEquals(resolution.origin(), Resolution.Origin.EXTERNAL_ANCESTOR);
        Assert.assertEquals(resolution.member(), MemberKey.of(RES + "Sub", "toString", "()Ljava/lang/String;"));
        // a method declared by the first ancestor outside the space is found there
        Assert.assertEquals(reference(RES + "Sub", "size", "()I", RefKind.METHOD).targets(),
                List.of(MemberKey.of("java/util/ArrayList", "size", "()I")));
    }

    @Test
    public void testAReferenceToAnArrayTypeResolvesThroughObjectAndNothingThrowsOnWhatLeadsNowhere() {
        // the code of Caller clones an int[]: invokevirtual [I.clone ()Ljava/lang/Object;
        Invocation clone = invocation("res/Caller", "invokevirtual", "[I", "clone", "()Ljava/lang/Object;");
        Resolution resolution = resolution(clone);
        Assert.assertEquals(resolution.status(), Resolution.Status.RESOLVED);
        Assert.assertEquals(resolution.targets(), List.of(MemberKey.of("java/lang/Object", "clone", "()Ljava/lang/Object;")));
        Assert.assertEquals(resolution.origin(), Resolution.Origin.EXTERNAL_OWNER);
        Assert.assertEquals(reference("[Ljava/lang/Object;", "clone", "()Ljava/lang/Object;", RefKind.METHOD).targets(),
                List.of(MemberKey.of("java/lang/Object", "clone", "()Ljava/lang/Object;")));
        // an owner nobody knows: unresolved, and it says so
        Resolution unknown = reference("no/such/Class", "F", "I", RefKind.FIELD);
        Assert.assertEquals(unknown.status(), Resolution.Status.UNRESOLVED);
        Assert.assertEquals(unknown.origin(), Resolution.Origin.EXTERNAL_OWNER);
        Assert.assertTrue(unknown.reason().contains("no/such/Class"), unknown.reason());
        Assert.assertTrue(unknown.reason().contains("does not know"), "the reason says that the class is unknown: " + unknown.reason());
        // a lookup that reaches a superclass nobody knows stops there and names it: the field may be declared there
        Resolution above = reference(RES + "IntoUnknown", "F", "I", RefKind.FIELD);
        Assert.assertEquals(above.status(), Resolution.Status.UNRESOLVED);
        Assert.assertEquals(above.origin(), Resolution.Origin.EXTERNAL_ANCESTOR);
        Assert.assertTrue(above.reason().contains("no/such/Super"), "the reason names the class that stopped the lookup: " + above.reason());
        Assert.assertTrue(above.reason().contains("does not know"), above.reason());
        // the same for a method: the chain of superclasses stops at the class nobody knows
        Resolution aboveMethod = reference(RES + "IntoUnknown", "nothing", "()V", RefKind.METHOD);
        Assert.assertEquals(aboveMethod.status(), Resolution.Status.UNRESOLVED);
        Assert.assertTrue(aboveMethod.reason().contains("no/such/Super"), "the reason names the class that stopped the lookup: " + aboveMethod.reason());
        // ... and the superinterfaces of a class are searched after its chain: an interface nobody knows is named too
        Resolution unknownFace = reference(RES + "ImplementsUnknown", "nothing", "()V", RefKind.METHOD);
        Assert.assertEquals(unknownFace.status(), Resolution.Status.UNRESOLVED);
        Assert.assertTrue(unknownFace.reason().contains("no/such/Face"), "the reason names the superinterface that could not be searched: "
                + unknownFace.reason());
        // a reference whose NameAndType leads nowhere (a name index of 0) is unresolved, not an exception
        ClassFileEntry refs = entry("sample/Sample");
        ClassFile model = refs.classFile();
        int broken = -1;
        for (int i = 0; i < model.getConstantPoolList().size() && broken < 0; i++) {
            if (model.getConstantPoolList().get(i) instanceof annotate4j.classfile.structure.constantpool.FieldRefInfo field) {
                annotate4j.classfile.structure.constantpool.NameAndTypeInfo nameAndType =
                        (annotate4j.classfile.structure.constantpool.NameAndTypeInfo) model.getConstantPoolList()
                                .get((field.getNameAndTypeIndex() & 0xFFFF) - 1);
                if ((nameAndType.getNameIndex() & 0xFFFF) == 0) {
                    broken = i + 1;
                }
            }
        }
        Assert.assertTrue(broken > 0, "the fixture holds a reference with no name");
        Resolution nameless = linker.resolve(base, refs, broken);
        Assert.assertEquals(nameless.status(), Resolution.Status.UNRESOLVED);
        Assert.assertNotNull(nameless.reason());
        // the catch-all handlers of Caller (a zero catch_type) and its interface owner give no exception
        ClassFileEntry caller = entry("res/Caller");
        Assert.assertFalse(linker.invocations(caller).isEmpty());
        for (Resolution each : linker.resolutions(caller)) {
            Assert.assertNotNull(each.toString());
        }
        Assert.assertEquals(reference(RES + "OnlyI", "m", "()I", RefKind.METHOD).targets(), targets(RES + "I@base#m:()I"),
                "a default method is found in the superinterface of a class");
    }

    @Test
    public void testTheInvocationsOfAFileAreKnownWithTheirOperand() {
        ClassFileEntry caller = entry("res/Caller");
        List<Invocation> invocations = linker.invocations(caller);
        // the constructor of Caller invokes the constructor of Object with invokespecial
        Assert.assertEquals(invocations.stream().map(Invocation::mnemonic).distinct().sorted().toList(),
                List.of("invokeinterface", "invokespecial", "invokevirtual"));
        Assert.assertEquals(invocations.size(), 8, "<init>, throughC, throughI, throughAmbiguous, throughMost, text, same, copy");
        for (Invocation invocation : invocations) {
            Assert.assertTrue(invocation.site().isInstruction());
            Assert.assertEquals(invocation.mnemonic(), ((Operation) invocation.site().owner()).getMnemonic());
            Assert.assertEquals(invocation.isVirtual(), !invocation.mnemonic().equals("invokespecial"),
                    "invokevirtual and invokeinterface select a method");
            Assert.assertEquals(invocation.member().owner(), invocation.owner());
        }
        // the hand-built class: one invokevirtual and the instructions that do not address the pool
        ClassFileEntry refs = entry("sample/Sample");
        List<Invocation> built = linker.invocations(refs);
        Assert.assertEquals(built.size(), 2, built.toString());
        Assert.assertEquals(built.get(0).owner(), RES + "TwoDefaults");
        Assert.assertEquals(built.get(0).site().location(), "sample/Sample@base (added by hand) / method #1 «run» () / attribute «Code»"
                + " / code[0]");
        Assert.assertEquals(built.get(1).owner(), RES + "DefaultAndAbstract");
        Assert.assertEquals(built.get(1).site().location(), "sample/Sample@base (added by hand) / method #2 «other» () / attribute «Code»"
                + " / code[0]");
        Assert.assertTrue(invocation("res/Caller", "invokevirtual", RES + "Nope", "x", "()V") == null);
    }

    // ---- the fixtures ----

    private static Map<String, String> sources(String... namesAndSources) {
        Map<String, String> sources = new LinkedHashMap<String, String>();
        for (int i = 0; i < namesAndSources.length; i += 2) {
            sources.put(RES + namesAndSources[i] + ".java", "package res;\n\n" + namesAndSources[i + 1]);
        }
        return sources;
    }

    /**
     * The model of a compiled class under another name and with other interfaces: the
     * class it declares gets the new name, the interface indexes, and the entries of the
     * pool they need.
     *
     * @param model      a loaded class file
     * @param name       the binary name the class gets
     * @param interfaces the binary names of the interfaces it implements
     * @return the model
     */
    private static ClassFile withInterfaces(ClassFile model, String name, String... interfaces) {
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        model.setThisClassIndex((short) classEntry(pool, name));
        List<Short> indexes = new ArrayList<Short>();
        for (String implemented : interfaces) {
            indexes.add((short) classEntry(pool, implemented));
        }
        model.setInterfaceIndexList(indexes);
        model.setInterfacesCount((short) indexes.size());
        model.setConstantPoolCount((short) (pool.size() + 1));
        return model;
    }

    private static int classEntry(List<ConstantPoolItem> pool, String name) {
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof ClassInfo classInfo && name.equals(((Utf8Info) pool.get((classInfo.getNameIndex() & 0xFFFF) - 1)).getBytesStr())) {
                return i + 1;
            }
        }
        Utf8Info utf8 = new Utf8Info();
        utf8.setTag((byte) 1);
        utf8.setBytes(annotate4j.classfile.utils.ModifiedUtf8.encode(name));
        utf8.setLength((short) utf8.getBytes().length);
        pool.add(utf8);
        ClassInfo classInfo = new ClassInfo();
        classInfo.setTag((byte) 7);
        classInfo.setNameIndex((short) pool.size());
        pool.add(classInfo);
        return pool.size();
    }

    /**
     * A class built by hand that holds references no compiler writes: the two
     * {@code invokevirtual} of its {@code code[]} and the member references of its pool,
     * each addressed by {@link #reference}.
     */
    private static byte[] references() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int twoDefaults = builder.classEntry(builder.utf8(RES + "TwoDefaults"));
        int defaultAndAbstract = builder.classEntry(builder.utf8(RES + "DefaultAndAbstract"));
        int m = builder.nameAndType(builder.utf8("m"), builder.utf8("()I"));
        int first = builder.reference(10, twoDefaults, m);
        int second = builder.reference(10, defaultAndAbstract, m);
        builder.method(0x0001, "run", "()V").code(new byte[]{(byte) 0xB6, (byte) (first >>> 8), (byte) first, 0x57, (byte) 0xB1});
        builder.method(0x0001, "other", "()V").code(new byte[]{(byte) 0xB6, (byte) (second >>> 8), (byte) second, 0x57, (byte) 0xB1});
        // a method reference to an interface, an interface method reference to a class, and the rules of the interface method lookup
        builder.reference(10, builder.classEntry(builder.utf8(RES + "I")), m);
        builder.reference(11, builder.classEntry(builder.utf8(RES + "Base")), m);
        int psChild = builder.classEntry(builder.utf8(RES + "PSChild"));
        builder.reference(11, psChild, builder.nameAndType(builder.utf8("helper"), builder.utf8("()I")));
        builder.reference(11, psChild, builder.nameAndType(builder.utf8("statich"), builder.utf8("()I")));
        builder.reference(11, psChild, builder.nameAndType(builder.utf8("ps"), builder.utf8("()I")));
        builder.reference(11, psChild, builder.nameAndType(builder.utf8("toString"), builder.utf8("()Ljava/lang/String;")));
        builder.reference(11, psChild, builder.nameAndType(builder.utf8("clone"), builder.utf8("()Ljava/lang/Object;")));
        builder.reference(11, psChild, builder.nameAndType(builder.utf8("wait"), builder.utf8("()V")));
        builder.reference(11, psChild, builder.nameAndType(builder.utf8("wait"), builder.utf8("(J)V")));
        builder.reference(11, psChild, builder.nameAndType(builder.utf8("registerNatives"), builder.utf8("()V")));
        // signature-polymorphic methods under descriptors of their own
        int methodHandle = builder.classEntry(builder.utf8("java/lang/invoke/MethodHandle"));
        builder.reference(10, methodHandle, builder.nameAndType(builder.utf8("invokeExact"), builder.utf8("(ILjava/lang/String;)Ljava/lang/Object;")));
        builder.reference(10, methodHandle, builder.nameAndType(builder.utf8("invoke"), builder.utf8("()V")));
        builder.reference(10, methodHandle, builder.nameAndType(builder.utf8("asType"), builder.utf8("()V")));
        // fields: a field through the superinterfaces, and owners that lead nowhere
        int ints = builder.nameAndType(builder.utf8("F"), builder.utf8("I"));
        builder.reference(9, builder.classEntry(builder.utf8(RES + "Fc2")), ints);
        builder.reference(9, builder.classEntry(builder.utf8(RES + "Fc")), ints);
        builder.reference(9, builder.classEntry(builder.utf8(RES + "BaseF")), ints);
        builder.reference(9, builder.classEntry(builder.utf8("no/such/Class")), ints);
        builder.reference(9, builder.classEntry(builder.utf8(RES + "IntoUnknown")), ints);
        builder.reference(10, builder.classEntry(builder.utf8(RES + "IntoUnknown")),
                builder.nameAndType(builder.utf8("nothing"), builder.utf8("()V")));
        builder.reference(10, builder.classEntry(builder.utf8(RES + "ImplementsUnknown")),
                builder.nameAndType(builder.utf8("nothing"), builder.utf8("()V")));
        builder.reference(9, builder.classEntry(builder.utf8(RES + "C")), builder.nameAndType(0, builder.utf8("I")));
        // arrays and the ancestors of Sub
        int clone = builder.nameAndType(builder.utf8("clone"), builder.utf8("()Ljava/lang/Object;"));
        builder.reference(10, builder.classEntry(builder.utf8("[Ljava/lang/Object;")), clone);
        builder.reference(10, builder.classEntry(builder.utf8("[I")), clone);
        int size = builder.nameAndType(builder.utf8("size"), builder.utf8("()I"));
        builder.reference(10, builder.classEntry(builder.utf8(RES + "Sub")), size);
        builder.reference(10, builder.classEntry(builder.utf8(RES + "OutsideFirst")), size);
        builder.reference(10, builder.classEntry(builder.utf8(RES + "C")), builder.nameAndType(builder.utf8("nothing"), builder.utf8("()V")));
        builder.reference(10, builder.classEntry(builder.utf8(RES + "OnlyI")), m);
        return builder.build(52, 0);
    }

    private static ClassFileEntry entry(String name) {
        return space.node(name).base().orElseThrow();
    }

    private static int poolIndex(ClassFileEntry entry, String owner, String name, String descriptor) {
        ClassFile model = entry.classFile();
        for (int i = 0; i < model.getConstantPoolList().size(); i++) {
            ConstantPoolItem item = model.getConstantPoolList().get(i);
            // the broken reference of the fixture (a name index of 0) is no candidate
            if (item instanceof annotate4j.classfile.structure.constantpool.CommonRefInfo reference
                    && (reference.getNameAndTypeIndex() & 0xFFFF) != 0 && (reference.getClassIndex() & 0xFFFF) != 0) {
                annotate4j.classfile.structure.constantpool.NameAndTypeInfo nat =
                        (annotate4j.classfile.structure.constantpool.NameAndTypeInfo) model.getConstantPoolList()
                                .get((reference.getNameAndTypeIndex() & 0xFFFF) - 1);
                ClassInfo ownerInfo = (ClassInfo) model.getConstantPoolList().get((reference.getClassIndex() & 0xFFFF) - 1);
                if ((nat.getNameIndex() & 0xFFFF) != 0
                        && owner.equals(utf8(model, ownerInfo.getNameIndex())) && name.equals(utf8(model, nat.getNameIndex()))
                        && descriptor.equals(utf8(model, nat.getDescriptorIndex()))) {
                    return i + 1;
                }
            }
        }
        return -1;
    }

    private static String utf8(ClassFile model, short index) {
        return ((Utf8Info) model.getConstantPoolList().get((index & 0xFFFF) - 1)).getBytesStr();
    }

    /** The resolution of a reference of the hand-built class in the base view. */
    private static Resolution reference(String owner, String name, String descriptor, RefKind kind) {
        ClassFileEntry refs = entry("sample/Sample");
        int index = poolIndex(refs, owner, name, descriptor);
        Assert.assertTrue(index > 0, "the fixture holds a reference to " + owner + "." + name + descriptor);
        Resolution resolution = linker.resolve(base, refs, index);
        Assert.assertEquals(resolution.kind(), kind);
        return resolution;
    }

    private static Invocation invocation(String className, String mnemonic, String owner, String name, String descriptor) {
        ClassFileEntry entry = entry(className);
        for (Invocation invocation : linker.invocations(entry)) {
            if (invocation.mnemonic().equals(mnemonic) && invocation.member().equals(MemberKey.of(owner, name, descriptor))) {
                return invocation;
            }
        }
        return null;
    }

    private static Resolution resolution(Invocation invocation) {
        Assert.assertNotNull(invocation, "the fixture has the invocation");
        return linker.resolve(base, entryOf(invocation), invocation.site().index());
    }

    private static ClassFileEntry entryOf(Invocation invocation) {
        return invocation.site().entry();
    }

    /** The physical keys the test writes as {@code owner@base#name:descriptor}. */
    private static List<MemberKey> targets(String... keys) {
        List<MemberKey> members = new ArrayList<MemberKey>();
        for (String key : keys) {
            int at = key.indexOf('@');
            int hash = key.indexOf('#');
            int colon = key.indexOf(':');
            members.add(MemberKey.of(key.substring(0, at), key.substring(hash + 1, colon), key.substring(colon + 1))
                    .in(key.substring(at + 1, hash).equals("base") ? 0 : Integer.parseInt(key.substring(at + 1, hash))));
        }
        return members;
    }

    /** The selected methods as the test writes them: one key per runtime class. */
    private static Map<String, List<String>> selected(Selection selection) {
        Map<String, List<String>> selected = new TreeMap<String, List<String>>();
        for (Map.Entry<String, List<MemberKey>> each : selection.selected().entrySet()) {
            List<String> keys = new ArrayList<String>();
            for (MemberKey key : each.getValue()) {
                keys.add(key.toString());
            }
            selected.put(each.getKey(), keys);
        }
        return selected;
    }
}
