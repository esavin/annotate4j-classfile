package annotate4j.classfile.link;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.space.ClassSpace;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The external declarations of the reference linker (plan task 3.3): the classes and
 * interfaces the class space does not hold are read from the platform of the running
 * virtual machine — through the platform class loader, without initializing a class, and
 * never through the system class path — with their superclass, their interfaces, their
 * fields, their methods <b>and their constructors</b>. A signature-polymorphic method of
 * {@code MethodHandle} or {@code VarHandle} is marked, so that a reference with any
 * descriptor resolves to it. A class the machine does not load, or one whose declared
 * members can not be read, is unknown, and nothing throws. A deterministic provider
 * answers exactly what it was given.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ExternalDeclarationProviderTest {

    private static final String METHOD_HANDLE = "java/lang/invoke/MethodHandle";
    private static final String VAR_HANDLE = "java/lang/invoke/VarHandle";

    /** A class whose method signature names a type that is not there. */
    private static final Map<String, String> BROKEN = Map.of(
            "p/Broken.java", "package p;\n\npublic class Broken {\n    public Missing make() {\n        return null;\n    }\n"
                    + "\n    public int ok() {\n        return 1;\n    }\n}\n",
            "p/Missing.java", "package p;\n\npublic class Missing {\n}\n");

    @Test
    public void testAPlatformInterfaceIsReadWithItsMethodsAndTheirFlags() {
        ExternalClass comparable = ExternalDeclarationProvider.platform().externalClass("java/lang/Comparable").orElseThrow();
        Assert.assertTrue(comparable.interfaceType(), "Comparable is an interface");
        Assert.assertFalse(comparable.array());
        Assert.assertNull(comparable.superclass(), "an interface has no superclass here");
        Assert.assertEquals(comparable.interfaces(), List.of(), "Comparable extends no interface");
        Assert.assertTrue(comparable.has(AccessFlags.PUBLIC | AccessFlags.INTERFACE | AccessFlags.ABSTRACT),
                "public interface abstract: " + comparable.accessFlags());
        ExternalMember compareTo = comparable.member("compareTo", "(Ljava/lang/Object;)I").orElseThrow();
        Assert.assertEquals(compareTo.accessFlags(), AccessFlags.PUBLIC | AccessFlags.ABSTRACT);
        Assert.assertFalse(compareTo.signaturePolymorphic());
        Assert.assertTrue(compareTo.isMethod());
        Assert.assertTrue(comparable.declares("compareTo", "(Ljava/lang/Object;)I"));
        Assert.assertTrue(comparable.member("compareTo", "(Ljava/lang/Object;)Ljava/lang/Object;").isEmpty(),
                "the erasure of the parameter is Object and the result is an int");
        // the flags as text, for the reports
        Assert.assertEquals(AccessFlags.describe(compareTo.accessFlags()), "public abstract");
        Assert.assertEquals(AccessFlags.describe(0), "");
    }

    @Test
    public void testTheHierarchyOfAPlatformClassIsRead() {
        ExternalDeclarationProvider platform = ExternalDeclarationProvider.platform();
        ExternalClass arrayList = platform.externalClass("java/util/ArrayList").orElseThrow();
        Assert.assertFalse(arrayList.interfaceType());
        Assert.assertEquals(arrayList.superclass(), "java/util/AbstractList");
        Assert.assertTrue(arrayList.interfaces().containsAll(List.of("java/util/List", "java/lang/Cloneable", "java/io/Serializable")),
                String.valueOf(arrayList.interfaces()));
        Assert.assertTrue(arrayList.has(AccessFlags.PUBLIC));

        ExternalClass object = platform.externalClass("java/lang/Object").orElseThrow();
        Assert.assertNull(object.superclass(), "java/lang/Object has no superclass");
        Assert.assertEquals(object.interfaces(), List.of());
        Assert.assertTrue(object.declares("toString", "()Ljava/lang/String;"));
        Assert.assertTrue(object.declares("clone", "()Ljava/lang/Object;"));
        Assert.assertTrue(object.member("clone", "()Ljava/lang/Object;").orElseThrow().has(AccessFlags.PROTECTED));

        ExternalClass list = platform.externalClass("java/util/List").orElseThrow();
        Assert.assertTrue(list.interfaceType());
        Assert.assertNull(list.superclass(), "an interface has no superclass here");
        // the direct interfaces only: since Java 21 List extends SequencedCollection, which extends Collection
        Assert.assertEquals(list.interfaces(), List.of("java/util/SequencedCollection"));
        Assert.assertTrue(platform.externalClass("java/util/SequencedCollection").orElseThrow().interfaces()
                .contains("java/util/Collection"));
        Assert.assertTrue(list.declares("size", "()I"), "the declaration of the interface itself");
        Assert.assertTrue(list.declares("equals", "(Ljava/lang/Object;)Z"), "List declares equals itself");
        Assert.assertFalse(list.declares("toString", "()Ljava/lang/String;"), "inherited from Object, not declared");

        // a field is a member too, with a field descriptor
        ExternalClass integer = platform.externalClass("java/lang/Integer").orElseThrow();
        ExternalMember value = integer.member("value", "I").orElseThrow();
        Assert.assertFalse(value.isMethod());
        Assert.assertTrue(value.has(AccessFlags.PRIVATE | AccessFlags.FINAL));
    }

    @Test
    public void testAConstructorIsAMemberNamedInit() {
        ExternalClass arrayList = ExternalDeclarationProvider.platform().externalClass("java/util/ArrayList").orElseThrow();
        ExternalMember constructor = arrayList.member("<init>", "(I)V").orElseThrow();
        Assert.assertTrue(constructor.isMethod());
        Assert.assertTrue(constructor.has(AccessFlags.PUBLIC));
        Assert.assertTrue(arrayList.declares("<init>", "()V"), "ArrayList()");
        Assert.assertTrue(arrayList.declares("<init>", "(Ljava/util/Collection;)V"), "ArrayList(Collection)");
        Assert.assertFalse(arrayList.declares("<init>", "(Ljava/lang/Object;)V"));
    }

    @Test
    public void testSignaturePolymorphicMethodsAreMarked() {
        ExternalDeclarationProvider platform = ExternalDeclarationProvider.platform();
        // the JVM specification, section 2.9.3: declared in MethodHandle or VarHandle, one parameter Object[],
        // ACC_NATIVE and ACC_VARARGS
        ExternalClass methodHandle = platform.externalClass(METHOD_HANDLE).orElseThrow();
        for (String name : List.of("invoke", "invokeExact")) {
            ExternalMember polymorphic = methodHandle.polymorphic(name).orElseThrow();
            Assert.assertTrue(polymorphic.signaturePolymorphic(), name);
            Assert.assertEquals(polymorphic.descriptor(), "([Ljava/lang/Object;)Ljava/lang/Object;", name);
            Assert.assertTrue(polymorphic.has(AccessFlags.NATIVE | AccessFlags.VARARGS), "native and varargs: " + name);
            Assert.assertEquals(polymorphic.accessFlags(), AccessFlags.PUBLIC | AccessFlags.FINAL | AccessFlags.NATIVE
                    | AccessFlags.VARARGS, name);
        }
        ExternalClass varHandle = platform.externalClass(VAR_HANDLE).orElseThrow();
        for (String name : List.of("get", "set", "getVolatile", "setVolatile", "getOpaque", "setOpaque", "getAcquire",
                "setRelease", "compareAndSet", "compareAndExchange", "getAndSet", "getAndAdd")) {
            Assert.assertTrue(varHandle.polymorphic(name).isPresent(), "a signature-polymorphic access method: " + name);
        }
        // the ordinary methods of the two classes are not signature polymorphic
        Assert.assertTrue(methodHandle.member("asType", "(Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;").isPresent());
        Assert.assertTrue(methodHandle.polymorphic("asType").isEmpty());
        Assert.assertTrue(methodHandle.polymorphic("noSuchMethod").isEmpty());
        Assert.assertTrue(varHandle.polymorphic("withVarType").isEmpty(), "an ordinary method of VarHandle");
        // a class that is neither of the two has none
        Assert.assertTrue(platform.externalClass("java/lang/Object").orElseThrow().polymorphic("invokeExact").isEmpty());
    }

    @Test
    public void testAClassTheVirtualMachineDoesNotLoadIsUnknown() {
        ExternalDeclarationProvider platform = ExternalDeclarationProvider.platform();
        Assert.assertTrue(platform.externalClass("no/such/Class").isEmpty());
        Assert.assertTrue(platform.externalClass("org/yaml/snakeyaml/nodes/Node").isEmpty(), "not a platform class");
        Assert.assertTrue(platform.externalClass("").isEmpty());
        Assert.assertTrue(platform.externalClass("java/lang/Object[]").isEmpty(), "not a binary name");
    }

    @Test
    public void testAClassWhoseMembersCanNotBeReadIsUnknownAndBreaksNothing() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(BROKEN, "--release", "8");
        Files.delete(classes.resolve("p/Missing.class"));
        URLClassLoader loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        try {
            Class<?> broken = Class.forName("p.Broken", false, loader);
            Assert.assertEquals(broken.getSuperclass(), Object.class, "the class itself loads");
            Assert.assertThrows(NoClassDefFoundError.class, () -> broken.getDeclaredMethods());
        } finally {
            loader.close();
        }
        try (URLClassLoader again = new URLClassLoader(new URL[]{classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            ExternalDeclarationProvider provider = new PlatformExternalDeclarationProvider(again);
            Assert.assertTrue(provider.externalClass("p/Broken").isEmpty(), "a class whose members can not be read is unknown");
            Assert.assertTrue(provider.externalClass("p/Missing").isEmpty());
            // and the provider goes on
            Assert.assertTrue(provider.externalClass("java/lang/Object").isPresent());
            // asked twice: the unknown answer is kept, and nothing throws the second time
            Assert.assertTrue(provider.externalClass("p/Broken").isEmpty());
        }
    }

    @Test
    public void testAnArrayTypeIsAKnownClassWithTheMakeupOfAnArray() {
        ExternalDeclarationProvider platform = ExternalDeclarationProvider.platform();
        for (String array : List.of("[I", "[Ljava/lang/String;", "[[Lno/such/Class;", "[Lp/Broken;")) {
            ExternalClass type = platform.externalClass(array).orElseThrow();
            Assert.assertTrue(type.array(), array);
            Assert.assertEquals(type.name(), array);
            Assert.assertEquals(type.superclass(), "java/lang/Object", array);
            Assert.assertEquals(type.interfaces(), List.of("java/lang/Cloneable", "java/io/Serializable"), array);
            Assert.assertTrue(type.members().isEmpty(), array);
            Assert.assertTrue(type.has(AccessFlags.PUBLIC | AccessFlags.FINAL | AccessFlags.ABSTRACT), array);
        }
    }

    @Test
    public void testADeterministicProviderAnswersWhatItWasGiven() {
        ExternalClass comparable = ExternalClass.builder("java/lang/Comparable")
                .flags(AccessFlags.PUBLIC | AccessFlags.INTERFACE | AccessFlags.ABSTRACT).interfaceType()
                .method("compareTo", "(Ljava/lang/Object;)I", AccessFlags.PUBLIC | AccessFlags.ABSTRACT).build();
        ExternalClass buffer = ExternalClass.builder("java/nio/Buffer")
                .flags(AccessFlags.PUBLIC | AccessFlags.ABSTRACT).superclass("java/lang/Object")
                .field("address", "J", AccessFlags.PRIVATE)
                .method("polymorphic", "(I)Ljava/lang/Object;", AccessFlags.PUBLIC | AccessFlags.FINAL | 0x0100 | 0x0080).build();
        ExternalDeclarationProvider fixed = FixedExternals.of(comparable, buffer);
        Assert.assertSame(fixed.externalClass("java/lang/Comparable").orElseThrow(), comparable);
        Assert.assertSame(fixed.externalClass("java/nio/Buffer").orElseThrow(), buffer);
        Assert.assertTrue(fixed.externalClass("java/lang/Object").isEmpty(), "nothing else is known, not even Object");
        Assert.assertTrue(fixed.externalClass("java/lang/Integer").isEmpty());
        Assert.assertTrue(buffer.member("address", "J").orElseThrow().has(AccessFlags.PRIVATE));
        Assert.assertTrue(buffer.polymorphic("polymorphic").isEmpty(), "not declared as signature polymorphic");
        ExternalClass marked = ExternalClass.builder("java/lang/invoke/MethodHandle").polymorphic("invokeExact",
                "([Ljava/lang/Object;)Ljava/lang/Object;", AccessFlags.PUBLIC | AccessFlags.FINAL | 0x0100 | 0x0080).build();
        Assert.assertTrue(marked.polymorphic("invokeExact").orElseThrow().signaturePolymorphic());
        Assert.assertTrue(marked.member("invokeExact", "(I)Ljava/lang/Object;").isEmpty(), "declared with one descriptor only");
        Assert.assertTrue(ExternalDeclarationProvider.none().externalClass("java/lang/Object").isEmpty());
    }

    @Test
    public void testTheDefaultProviderIgnoresTheSystemClassPath() throws Exception {
        // the artifacts of the corpus are on the system class path of the tests: their classes must not answer
        Class<?> onTheClassPath = Class.forName("org.yaml.snakeyaml.Yaml", false, ClassLoader.getSystemClassLoader());
        Assert.assertNotNull(onTheClassPath, "the precondition: snakeyaml is on the system class path");
        ExternalDeclarationProvider platform = ExternalDeclarationProvider.platform();
        Assert.assertTrue(platform.externalClass("org/yaml/snakeyaml/Yaml").isEmpty(),
                "a class of the system class path is not a platform class");
        Assert.assertTrue(platform.externalClass("org/yaml/snakeyaml/nodes/Node").isEmpty());
        Assert.assertTrue(platform.externalClass("org/yaml/snakeyaml/nodes/Node").isEmpty(), "asked twice");
        Assert.assertTrue(platform.externalClass("java/util/ArrayList").isPresent(), "the platform is answered all the same");
    }

    @Test
    public void testTheLinkerTakesTheProviderItIsGiven() throws Exception {
        ClassSpace space = new ClassSpace();
        ExternalClass object = ExternalClass.builder("java/lang/Object").flags(AccessFlags.PUBLIC).build();
        FixedExternals fixed = FixedExternals.of(object);
        Linker linker = new Linker(space, fixed);
        Assert.assertSame(linker.externals(), fixed);
        Assert.assertSame(linker.space(), space);
        Assert.assertEquals(linker.versionStamp(), space.versionStamp());
        // without a provider: the platform classes
        Linker byDefault = space.linker();
        Assert.assertTrue(byDefault.externals() instanceof PlatformExternalDeclarationProvider);
        Assert.assertTrue(byDefault.externals().externalClass("java/lang/Object").isPresent());
        Assert.assertTrue(byDefault.externals().externalClass("org/yaml/snakeyaml/Yaml").isEmpty());
    }
}
