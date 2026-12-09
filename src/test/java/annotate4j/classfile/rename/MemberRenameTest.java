package annotate4j.classfile.rename;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The renaming of members (plan task 6.1, items (a) to (e) of the stage file): the frame
 * of the requests — a private method, a field —, the override family of an interface
 * method, the names a member may take, and what the mechanism refuses: a constructor, a
 * constant of an enumeration.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class MemberRenameTest {

    // ---- the frame: a private method and a field ----

    @Test
    public void testAPrivateMethodIsRenamedInItsDeclarationAndInItsReference() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int helper(int x) {
                                return x + 1;
                            }

                            public int run(int x) {
                                return helper(x);
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/A", "helper", "(I)I", "adjusted");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        Assert.assertEquals(report.renames().stream()
                        .filter(change -> change.kind().equals(RenameChange.METHOD))
                        .map(RenameChange::newKey).toList(),
                List.of("p/A#adjusted:(I)I"), "the renames of the report");
        Assert.assertEquals(report.renames().get(0).oldKey(), "p/A#helper:(I)I");
        Assert.assertTrue(hasMethodNamed(space, "p/A", "helper"), "the report changes nothing");
        Assert.assertEquals(renamer.apply().renames(), report.renames());
        Assert.assertTrue(hasMethodNamed(space, "p/A", "adjusted"), "the declaration has the new name");
        Assert.assertFalse(hasMethodNamed(space, "p/A", "helper"), "the declaration keeps the old name");
        // the reference of run() names the method by its new name
        ClassFile model = RenameFixtures.entry(space, "p/A").classFile();
        Assert.assertTrue(methodBodyNames(model, "run", "adjusted"), "the reference names the new name");
        Assert.assertFalse(methodBodyNames(model, "run", "helper"), "no place names the old name");
    }

    @Test
    public void testAFieldIsRenamedInItsDeclarationAndInItsReferences() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            public int count;

                            public int read() {
                                return count;
                            }
                        }
                        """,
                "p/B.java", """
                        package p;

                        public class B {
                            public int use(p.A a) {
                                return a.count;
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameField("p/A", "count", "I", "tally");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        Assert.assertEquals(report.renames().stream()
                        .filter(change -> change.kind().equals(RenameChange.FIELD))
                        .map(RenameChange::newKey).toList(),
                List.of("p/A#tally:I"), "the renames of the report");
        renamer.apply();
        Assert.assertTrue(hasFieldNamed(space, "p/A", "tally"), "the declaration has the new name");
        Assert.assertTrue(methodBodyNames(RenameFixtures.entry(space, "p/A").classFile(), "read", "tally"),
                "the reference of read() names the new name");
        Assert.assertTrue(methodBodyNames(RenameFixtures.entry(space, "p/B").classFile(), "use", "tally"),
                "the reference of B.use() names the new name");
    }

    // ---- (a) the override family of an interface method ----

    @Test
    public void testARequestForAnInterfaceMethodRenamesTheWholeFamily() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Task.java", """
                        package p;

                        public interface Task {
                            void run();
                        }
                        """,
                "p/One.java", """
                        package p;

                        public class One implements Task {
                            public void run() {
                            }
                        }
                        """,
                "p/Two.java", """
                        package p;

                        public class Two implements Task {
                            public void run() {
                            }
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public void go(p.Task task) {
                                task.run();
                            }
                        }
                        """), "--release", "8");
        // a request for the method of the interface: the family is the three
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Task", "run", "()V", "execute");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        Assert.assertEquals(renamesOf(report), List.of("p/One#execute:()V", "p/Task#execute:()V", "p/Two#execute:()V"),
                "the renames of the family, by their keys");
        renamer.apply();
        Assert.assertTrue(hasMethodNamed(space, "p/Task", "execute"), "the interface declares the new name");
        Assert.assertTrue(hasMethodNamed(space, "p/One", "execute"), "the first implementation declares the new name");
        Assert.assertTrue(hasMethodNamed(space, "p/Two", "execute"), "the second implementation declares the new name");
        Assert.assertTrue(methodBodyNames(RenameFixtures.entry(space, "p/Use").classFile(), "go", "execute"),
                "the reference names the new name");

        // a request for the method of one implementation: the same family
        ClassSpace again = RenameFixtures.space(Map.of(
                "p/Task.java", """
                        package p;

                        public interface Task {
                            void run();
                        }
                        """,
                "p/One.java", """
                        package p;

                        public class One implements Task {
                            public void run() {
                            }
                        }
                        """,
                "p/Two.java", """
                        package p;

                        public class Two implements Task {
                            public void run() {
                            }
                        }
                        """), "--release", "8");
        Renamer other = new Renamer(again, RenameOptions.defaults());
        other.renameMethod("p/One", "run", "()V", "execute");
        RenameReport theirs = other.check();
        Assert.assertFalse(theirs.hasErrors(), "the report has errors: " + theirs.problems());
        Assert.assertEquals(renamesOf(theirs), List.of("p/One#execute:()V", "p/Task#execute:()V", "p/Two#execute:()V"),
                "the same family from the implementation");
    }

    // ---- (g) the name a member may take ----

    @Test
    public void testTheNameOfAMemberOfTheSameClassAndDescriptorIsTaken() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int one(int x) {
                                return x;
                            }

                            private int two(int x) {
                                return x;
                            }

                            private long two(long x) {
                                return x;
                            }
                        }
                        """), "--release", "8");
        // the same descriptor in the same class: E-NAME-TAKEN
        Renamer taken = new Renamer(space, RenameOptions.defaults());
        taken.renameMethod("p/A", "one", "(I)I", "two");
        List<String> codes = RenameFixtures.codes(taken.check());
        Assert.assertTrue(codes.contains("E-NAME-TAKEN"), "the same name and descriptor in the class: " + codes);
        // the same name with another descriptor: methods of one name stay
        Renamer over = new Renamer(space, RenameOptions.defaults());
        over.renameMethod("p/A", "one", "(I)I", "second");
        Assert.assertFalse(over.check().hasErrors(), "a name another descriptor holds: " + over.check().problems());
        // the same descriptor in a descendant: E-NAME-TAKEN-IN-HIERARCHY
        ClassSpace family = RenameFixtures.space(Map.of(
                "p/Base.java", """
                        package p;

                        public class Base {
                            private int keep(int x) {
                                return x;
                            }
                        }
                        """,
                "p/Sub.java", """
                        package p;

                        public class Sub extends Base {
                            private int mine(int x) {
                                return x;
                            }
                        }
                        """), "--release", "8");
        Renamer below = new Renamer(family, RenameOptions.defaults());
        below.renameMethod("p/Base", "keep", "(I)I", "mine");
        Assert.assertTrue(RenameFixtures.codes(below.check()).contains("E-NAME-TAKEN-IN-HIERARCHY"),
                "the name a descendant declares: " + below.check().problems());
        Renamer above = new Renamer(family, RenameOptions.defaults());
        above.renameMethod("p/Sub", "mine", "(I)I", "keep");
        Assert.assertTrue(RenameFixtures.codes(above.check()).contains("E-NAME-TAKEN-IN-HIERARCHY"),
                "the name an ancestor declares: " + above.check().problems());
    }

    // ---- (e) a private method may share the name and the descriptor of a method outside ----

    @Test
    public void testAPrivateMethodMayShareTheNameAndDescriptorOfAnExternalMethod() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int size() {
                                return 1;
                            }

                            public int use() {
                                return size();
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/A", "size", "()I", "length");
        RenameReport report = renamer.check();
        // java/lang/Object declares no size(), but java/util/ArrayList does; and no class of the space extends it:
        // the private method overrides nothing, whatever the outside declares
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        renamer.apply();
        Assert.assertTrue(hasMethodNamed(space, "p/A", "length"), "the private method is renamed");
    }

    // ---- (c) what the mechanism does not give ----

    @Test
    public void testWhatTheMechanismDoesNotGive() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            public A() {
                            }

                            public void run() {
                            }
                        }
                        """,
                "p/E.java", """
                        package p;

                        public enum E {
                            X, Y
                        }
                        """), "--release", "8");
        // a constructor is never renamed
        Renamer constructor = new Renamer(space, RenameOptions.defaults());
        constructor.renameMethod("p/A", "<init>", "()V", "make");
        Assert.assertTrue(RenameFixtures.codes(constructor.check()).contains("E-RESERVED-NAME"),
                "a constructor: " + constructor.check().problems());
        // the initializer is never renamed
        Renamer initializer = new Renamer(space, RenameOptions.defaults());
        initializer.renameMethod("p/A", "<clinit>", "()V", "wake");
        Assert.assertTrue(RenameFixtures.codes(initializer.check()).contains("E-RESERVED-NAME"),
                "the initializer: " + initializer.check().problems());
        // the values() of an enumeration is found by the JDK by its name
        Renamer values = new Renamer(space, RenameOptions.defaults());
        values.renameMethod("p/E", "values", "()[Lp/E;", "all");
        Assert.assertTrue(RenameFixtures.codes(values.check()).contains("E-RESERVED-NAME"),
                "the values() of an enumeration: " + values.check().problems());
        // the valueOf(String) of an enumeration as well
        Renamer valueOf = new Renamer(space, RenameOptions.defaults());
        valueOf.renameMethod("p/E", "valueOf", "(Ljava/lang/String;)Lp/E;", "named");
        Assert.assertTrue(RenameFixtures.codes(valueOf.check()).contains("E-RESERVED-NAME"),
                "the valueOf(String) of an enumeration: " + valueOf.check().problems());
        // a field with ACC_ENUM is the constant of an enumeration
        Renamer constant = new Renamer(space, RenameOptions.defaults());
        constant.renameField("p/E", "X", "Lp/E;", "FIRST");
        Assert.assertTrue(RenameFixtures.codes(constant.check()).contains("E-RESERVED-NAME"),
                "the field of a constant of an enumeration: " + constant.check().problems());
    }

    // ---- helpers ----

    /** Whether the class declares a method under the name, whatever descriptor. */
    static boolean hasMethodNamed(ClassSpace space, String binaryName, String name) {
        for (Method method : members(space, binaryName).getMethodList()) {
            if (name.equals(methodName(space, binaryName, method))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the class declares a field under the name, whatever descriptor. */
    static boolean hasFieldNamed(ClassSpace space, String binaryName, String name) {
        for (Field field : members(space, binaryName).getFieldList()) {
            if (name.equals(fieldName(space, binaryName, field))) {
                return true;
            }
        }
        return false;
    }

    private static ClassFile members(ClassSpace space, String binaryName) {
        ClassFileEntry entry = RenameFixtures.entry(space, binaryName);
        return entry.classFile();
    }

    private static String methodName(ClassSpace space, String binaryName, Method method) {
        return text(space, binaryName, method.getNameIndex());
    }

    private static String fieldName(ClassSpace space, String binaryName, Field field) {
        return text(space, binaryName, field.getNameIndex());
    }

    private static String text(ClassSpace space, String binaryName, short index) {
        ClassFile model = RenameFixtures.entry(space, binaryName).classFile();
        return EditPlan.text(model.getConstantPoolList(), index & 0xFFFF);
    }

    /**
     * Whether the body of a method of a class holds a member reference that names the
     * member under the name: any reference — a field or a method — whose
     * {@code CONSTANT_NameAndType_info} entry spells the name.
     */
    static boolean methodBodyNames(ClassFile model, String method, String name) {
        annotate4j.classfile.structure.attribute.CodeAttribute code = null;
        for (Method member : model.getMethodList()) {
            String memberName = EditPlan.text(model.getConstantPoolList(), member.getNameIndex() & 0xFFFF);
            if (method.equals(memberName) && member.getAttributeList() != null) {
                for (annotate4j.classfile.structure.attribute.Attribute attribute : member.getAttributeList()) {
                    if (attribute instanceof annotate4j.classfile.structure.attribute.CodeAttribute found) {
                        code = found;
                    }
                }
            }
        }
        if (code == null || code.getOperationList() == null || code.getOperationList().getOperations() == null) {
            return false;
        }
        List<annotate4j.classfile.structure.constantpool.ConstantPoolItem> pool = model.getConstantPoolList();
        for (annotate4j.classfile.structure.operation.Operation operation : code.getOperationList().getOperations()) {
            Integer reference = operand(operation);
            if (reference == null || reference < 1 || reference > pool.size()
                    || !(pool.get(reference - 1) instanceof annotate4j.classfile.structure.constantpool.CommonRefInfo ref)) {
                continue;
            }
            int nat = ref.getNameAndTypeIndex() & 0xFFFF;
            if (nat >= 1 && nat <= pool.size()
                    && pool.get(nat - 1) instanceof annotate4j.classfile.structure.constantpool.NameAndTypeInfo pair) {
                String spelled = EditPlan.text(pool, pair.getNameIndex() & 0xFFFF);
                if (name.equals(spelled)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The operand of the operations that address a member reference, or {@code null}. */
    private static Integer operand(annotate4j.classfile.structure.operation.Operation operation) {
        if (operation instanceof annotate4j.classfile.structure.operation.GetfieldOperation get) {
            return get.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.PutfieldOperation put) {
            return put.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.GetstaticOperation get) {
            return get.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.PutstaticOperation put) {
            return put.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.InvokevirtualOperation invoke) {
            return invoke.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.InvokespecialOperation invoke) {
            return invoke.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.InvokestaticOperation invoke) {
            return invoke.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.InvokeinterfaceOperation invoke) {
            return invoke.getIndex() & 0xFFFF;
        }
        return null;
    }

    /** The new keys of the METHOD and FIELD renames of a report, in their order. */
    static List<String> renamesOf(RenameReport report) {
        List<String> keys = new java.util.ArrayList<String>();
        for (RenameChange change : report.renames()) {
            if (change.kind().equals(RenameChange.METHOD) || change.kind().equals(RenameChange.FIELD)) {
                keys.add(change.newKey());
            }
        }
        return keys;
    }
}
