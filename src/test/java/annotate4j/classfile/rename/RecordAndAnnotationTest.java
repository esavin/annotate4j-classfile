package annotate4j.classfile.rename;

import annotate4j.classfile.SharedPoolFixtures;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.StringInfo;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The elements of the annotations and the components of the records (plan tasks 6.3 and
 * 6.4 of the stage file): the element of an annotation is the method of its type, and
 * every annotation of that type names it; the component of a record is renamed as
 * a whole — the backing field, the accessor, the row of the {@code Record} attribute, the
 * parameter of the canonical constructor, the method handles of the
 * {@code ObjectMethods} bootstrap and the list of the names it reads — and the constant
 * of an enumeration is not renamed at all.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class RecordAndAnnotationTest {

    // ---- 6.3 (a) the element of an annotation ----

    @Test
    public void testTheElementOfAnAnnotationIsRenamedWithItsMethod() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Mark.java", """
                        package p;

                        import java.lang.annotation.ElementType;
                        import java.lang.annotation.Retention;
                        import java.lang.annotation.RetentionPolicy;
                        import java.lang.annotation.Target;

                        @Retention(RetentionPolicy.RUNTIME)
                        @Target({ElementType.TYPE, ElementType.METHOD})
                        public @interface Mark {
                            String value() default "";
                            int weight() default 1;
                        }
                        """,
                "p/Use.java", """
                        package p;

                        @Mark(value = "kept", weight = 2)
                        public class Use {
                            @Mark("method")
                            public void run() {
                            }

                            public void inner() {
                            }
                        }
                        """,
                "p/Holder.java", """
                        package p;

                        public class Holder {
                            @Mark(value = "on", weight = 3)
                            public void hold() {
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Mark", "value", "()Ljava/lang/String;", "label");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        renamer.apply();
        // both annotations name the element by its new name, and the annotation is read at run time
        ClassSpace reloaded = reload(space);
        ClassFileEntry use = RenameFixtures.entry(reloaded, "p/Use");
        List<String> elements = elementsOf(use);
        Assert.assertTrue(elements.contains("label"), "the annotations name the new element: " + elements);
        Assert.assertFalse(elements.contains("value"), "no annotation names the old element");
        try (URLClassLoader loader = loaderOf(reloaded)) {
            Class<?> marked = loader.loadClass("p.Use");
            Object annotation = marked.getAnnotation((Class) loader.loadClass("p.Mark"));
            String said = (String) annotation.getClass().getMethod("label").invoke(annotation);
            Assert.assertEquals(said, "kept", "the annotation is read at run time");
            int weight = (Integer) annotation.getClass().getMethod("weight").invoke(annotation);
            Assert.assertEquals(weight, 2, "the element the set does not rename keeps its value");
            Object onMethod = marked.getMethod("run").getAnnotation((Class) loader.loadClass("p.Mark"));
            String methodSaid = (String) onMethod.getClass().getMethod("label").invoke(onMethod);
            Assert.assertEquals(methodSaid, "method", "the annotation of a method is read at run time");
        }
    }

    @Test
    public void testTheNestedAnnotationAndItsDefaultAreKept() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Inner.java", """
                        package p;

                        import java.lang.annotation.Retention;
                        import java.lang.annotation.RetentionPolicy;

                        @Retention(RetentionPolicy.RUNTIME)
                        public @interface Inner {
                            String tag();
                        }
                        """,
                "p/Outer.java", """
                        package p;

                        import java.lang.annotation.Retention;
                        import java.lang.annotation.RetentionPolicy;

                        @Retention(RetentionPolicy.RUNTIME)
                        public @interface Outer {
                            Inner value() default @Inner(tag = "none");
                            Inner[] many() default {};
                        }
                        """,
                "p/Use.java", """
                        package p;

                        @Outer(value = @Inner(tag = "one"), many = {@Inner(tag = "two"), @Inner(tag = "three")})
                        public class Use {
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Inner", "tag", "()Ljava/lang/String;", "label");
        Assert.assertFalse(renamer.check().hasErrors(), "the report has errors: " + renamer.check().problems());
        renamer.apply();
        ClassSpace reloaded = reload(space);
        try (URLClassLoader loader = loaderOf(reloaded)) {
            Class<?> outer = loader.loadClass("p.Outer");
            Class<?> use = loader.loadClass("p.Use");
            Object annotation = use.getAnnotation((Class) outer);
            Object nested = annotation.getClass().getMethod("value").invoke(annotation);
            String said = (String) nested.getClass().getMethod("label").invoke(nested);
            Assert.assertEquals(said, "one", "the nested annotation is read at run time");
            Object[] many = (Object[]) annotation.getClass().getMethod("many").invoke(annotation);
            Assert.assertEquals(many.length, 2, "the array of nested annotations");
            String second = (String) many[1].getClass().getMethod("label").invoke(many[1]);
            Assert.assertEquals(second, "three", "the second of the array");
        }
    }

    // ---- 6.3 (c) the enumeration: the class is renamed, the constants are not ----

    @Test
    public void testTheRenamedEnumerationKeepsItsConstants() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Color.java", """
                        package p;

                        public enum Color {
                            RED, GREEN
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public String say(p.Color color) {
                                switch (color) {
                                    case RED:
                                        return "red";
                                    case GREEN:
                                        return "green";
                                    default:
                                        return "?";
                                }
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("p/Color", "q/Shade");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        renamer.apply();
        ClassSpace reloaded = reload(space);
        try (URLClassLoader loader = loaderOf(reloaded)) {
            Class<?> shade = loader.loadClass("q.Shade");
            Object red = Enum.valueOf((Class) shade, "RED");
            Assert.assertEquals(((Enum) red).name(), "RED", "Enum.name() says what it said");
            Object[] constants = shade.getEnumConstants();
            Assert.assertEquals(constants.length, 2, "the constants are there");
        }
    }

    @Test
    public void testTheStringOfTheConstantCreationIsNeverAdapted() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Color.java", """
                        package p;

                        public enum Color {
                            RED, GREEN
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("p/Color", "q/Shade");
        RenameReport report = renamer.apply();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        ClassSpace reloaded = reload(space);
        ClassFileEntry shade = RenameFixtures.entry(reloaded, "q/Shade");
        try (URLClassLoader loader = loaderOf(reloaded)) {
            Class<?> enumClass = loader.loadClass("q.Shade");
            Object red = Enum.valueOf((Class) enumClass, "RED");
            Assert.assertEquals(((Enum) red).name(), "RED", "the string of the creation is the name of the constant");
        }
    }

    // ---- 6.4 the component of a record ----

    @Test
    public void testTheComponentOfARecordIsRenamedAsAWhole() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Point.java", """
                        package p;

                        public record Point(int x, int y) {
                            public Point {
                            }

                            public Point(int both) {
                                this(both, both);
                            }

                            public int sum() {
                                return x + y;
                            }
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public String say(p.Point point) {
                                return point.toString() + "/" + point.x();
                            }
                        }
                        """), "--release", "17", "-parameters");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameRecordComponent("p/Point", "x", "I", "a");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        renamer.apply();
        ClassSpace reloaded = reload(space);
        ClassFileEntry point = RenameFixtures.entry(reloaded, "p/Point");
        // the row of the Record attribute names the component by its new name
        List<String> components = componentsOf(point);
        Assert.assertTrue(components.contains("a"), "the row of the record names the new name: " + components);
        Assert.assertFalse(components.contains("x"), "no row names the old name");
        try (URLClassLoader loader = loaderOf(reloaded)) {
            Class<?> pointClass = loader.loadClass("p.Point");
            Object instance = pointClass.getDeclaredConstructor(int.class, int.class).newInstance(1, 2);
            Assert.assertEquals(instance.toString(), "Point[a=1, y=2]", "toString() says the new name");
            Object component = pointClass.getRecordComponents()[0];
            Assert.assertEquals((String) component.getClass().getMethod("getName").invoke(component), "a",
                    "the record component is named a");
            // the parameter of the canonical constructor is named by the new name, and the overloaded one keeps its own
            java.lang.reflect.Parameter[] canonical = pointClass.getDeclaredConstructor(int.class, int.class).getParameters();
            Assert.assertEquals(canonical[0].getName(), "a", "the parameter of the canonical constructor");
            java.lang.reflect.Parameter[] overloaded = pointClass.getDeclaredConstructor(int.class).getParameters();
            Assert.assertEquals(overloaded[0].getName(), "both", "the parameter of the overloaded constructor");
        }
        // and the accessor of the record has the new name: the references follow it
        Assert.assertTrue(MemberApplicationTest.referenceNames(RenameFixtures.entry(reloaded, "p/Use"), "say", "a"),
                "the reference to the accessor names the new name");
        Assert.assertFalse(MemberApplicationTest.referenceNames(RenameFixtures.entry(reloaded, "p/Use"), "say", "x"),
                "no reference names the old accessor");
    }

    @Test
    public void testTheSharedStringOfTheComponentsIsCopiedForTheBootstrap() throws Exception {
        // the record whose bootstrap methods read the string "x;y" that one of its methods loads with ldc
        byte[] shared = SharedPoolFixtures.stringOfLdcAndBootstrapArgument();
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                annotate4j.classfile.JarFixtures.file("pkg/Point.class", shared)));
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameRecordComponent("pkg/Point", "x", "I", "a");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        renamer.apply();
        ClassSpace reloaded = reload(space);
        ClassFileEntry point = RenameFixtures.entry(reloaded, "pkg/Point");
        List<String> strings = stringsOf(point);
        Assert.assertTrue(strings.contains("a;y"), "the bootstrap reads the new names: " + strings);
        Assert.assertTrue(strings.contains("x;y"), "the string the method loads with ldc keeps its text");
        try (URLClassLoader loader = loaderOf(reloaded)) {
            Class<?> pointClass = loader.loadClass("pkg.Point");
            Object instance = pointClass.getDeclaredConstructor(int.class, int.class).newInstance(1, 2);
            Assert.assertEquals(instance.toString(), "Point[a=1, y=2]", "toString() says the new name");
        }
    }

    @Test
    public void testWhatTheRecordComponentRefuses() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Point.java", """
                        package p;

                        public record Point(int x, int y) {
                        }
                        """,
                "p/HasX.java", """
                        package p;

                        public interface HasX {
                            int x();
                        }
                        """,
                "p/FamilyPoint.java", """
                        package p;

                        public record FamilyPoint(int x) implements p.HasX {
                        }
                        """,
                "p/OuterPoint.java", """
                        package p;

                        import java.util.function.Supplier;

                        public record OuterPoint(Integer get) implements Supplier<Integer> {
                        }
                        """), "--release", "17");
        // the name of another component, whatever descriptor
        Renamer collision = new Renamer(space, RenameOptions.defaults());
        collision.renameRecordComponent("p/Point", "x", "I", "y");
        Assert.assertTrue(RenameFixtures.codes(collision.check()).contains("E-NAME-TAKEN"),
                "the name of another component: " + collision.check().problems());
        // the accessor of the component implements a method of the space: the family is P2
        Renamer family = new Renamer(space, RenameOptions.defaults());
        family.renameRecordComponent("p/FamilyPoint", "x", "I", "a");
        Assert.assertTrue(RenameFixtures.codes(family.check()).contains("E-RECORD-COMPONENT-FAMILY"),
                "the accessor implements HasX.x: " + family.check().problems());
        // the accessor of the component implements a method outside the space
        Renamer outer = new Renamer(space, RenameOptions.defaults());
        outer.renameRecordComponent("p/OuterPoint", "get", "Ljava/lang/Integer;", "fetch");
        Assert.assertTrue(RenameFixtures.codes(outer.check()).contains("E-EXTERNAL-OVERRIDE"),
                "the accessor implements Supplier.get: " + outer.check().problems());
        // and the backing field, and the accessor, are refused as their own requests
        Renamer field = new Renamer(space, RenameOptions.defaults());
        field.renameField("p/Point", "x", "I", "a");
        Assert.assertTrue(RenameFixtures.codes(field.check()).contains("E-RESERVED-NAME"),
                "the backing field: " + field.check().problems());
        Renamer accessor = new Renamer(space, RenameOptions.defaults());
        accessor.renameMethod("p/Point", "x", "()I", "a");
        Assert.assertTrue(RenameFixtures.codes(accessor.check()).contains("E-RESERVED-NAME"),
                "the accessor: " + accessor.check().problems());
    }

    @Test
    public void testTheBootstrapOfTheRecordTheMechanismDoesNotReadIsRefused() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Point.java", """
                        package p;

                        public record Point(int x, int y) {
                        }
                        """), "--release", "17");
        // the bootstrap methods lose the names of the components: the mechanism can not tell what to rewrite
        ClassFileEntry entry = RenameFixtures.entry(space, "p/Point");
        ClassFile file = entry.classFile();
        for (Attribute attribute : file.getAttributeList()) {
            if (attribute instanceof BootstrapMethodsAttribute bootstraps && bootstraps.getBootstrapMethods() != null) {
                for (BootstrapMethod bootstrap : bootstraps.getBootstrapMethods()) {
                    if (bootstrap.getBootstrapArguments() != null && bootstrap.getBootstrapArguments().size() > 1) {
                        bootstrap.getBootstrapArguments().remove(1);
                    }
                }
            }
        }
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameRecordComponent("p/Point", "x", "I", "a");
        Assert.assertTrue(RenameFixtures.codes(renamer.check()).contains("E-BOOTSTRAP-UNSUPPORTED"),
                "the bootstrap without the names of the components: " + renamer.check().problems());
    }

    // ---- helpers ----

    /** The space as a loader over a written jar of it reads it: the same bytes the oracles ask of. */
    static ClassSpace reload(ClassSpace space) throws IOException {
        Path jar = Files.createTempDirectory("rename-record").resolve("out.jar");
        write(space, jar);
        return RenameFixtures.load(jar);
    }

    /** A loader over a written jar of the space, with the platform as its parent. */
    static URLClassLoader loaderOf(ClassSpace space) throws IOException {
        Path jar = Files.createTempDirectory("rename-record").resolve("out.jar");
        write(space, jar);
        return new URLClassLoader(new URL[]{jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    private static void write(ClassSpace space, Path jar) throws IOException {
        try {
            space.write(jar);
        } catch (annotate4j.core.bin.dump.exceptions.FieldWriteException e) {
            throw new IOException("the space can not be written", e);
        }
    }

    /** The names the elements of the annotations of the file spell, wherever the file holds an annotation. */
    static List<String> elementsOf(ClassFileEntry entry) {
        List<String> names = new java.util.ArrayList<String>();
        List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        collectElements(entry.classFile().getAttributeList(), pool, names);
        if (entry.classFile().getFieldList() != null) {
            for (annotate4j.classfile.structure.Field field : entry.classFile().getFieldList()) {
                if (field != null) {
                    collectElements(field.getAttributeList(), pool, names);
                }
            }
        }
        if (entry.classFile().getMethodList() != null) {
            for (annotate4j.classfile.structure.Method method : entry.classFile().getMethodList()) {
                if (method != null) {
                    collectElements(method.getAttributeList(), pool, names);
                }
            }
        }
        return names;
    }

    /** The elements of the annotations of the attributes, and of the nested annotations of their values. */
    private static void collectElements(List<Attribute> attributes, List<ConstantPoolItem> pool, List<String> names) {
        if (attributes == null) {
            return;
        }
        for (Attribute attribute : attributes) {
            if (attribute instanceof annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute visible
                    && visible.getAnnotationList() != null) {
                for (annotate4j.classfile.structure.annotation.Annotation annotation : visible.getAnnotationList()) {
                    collectElementsOf(annotation, pool, names);
                }
            }
        }
    }

    private static void collectElementsOf(annotate4j.classfile.structure.annotation.Annotation annotation,
                                          List<ConstantPoolItem> pool, List<String> names) {
        if (annotation == null || annotation.getElementValuePairList() == null) {
            return;
        }
        for (annotate4j.classfile.structure.annotation.ElementValuePair pair : annotation.getElementValuePairList()) {
            if (pair == null) {
                continue;
            }
            String name = EditPlan.text(pool, pair.getElementNameIndex() & 0xFFFF);
            if (name != null) {
                names.add(name);
            }
            collectElementsOf(pair.getElementValue() instanceof annotate4j.classfile.structure.annotation.AnnotationValue nested
                    ? nested.getAnnotationValue() : null, pool, names);
        }
    }

    /** The names the rows of the {@code Record} attribute of the file spell. */
    static List<String> componentsOf(ClassFileEntry entry) {
        List<String> names = new java.util.ArrayList<String>();
        List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        for (Attribute attribute : entry.classFile().getAttributeList()) {
            if (attribute instanceof RecordAttribute record && record.getComponents() != null) {
                for (RecordComponentInfo component : record.getComponents()) {
                    String name = EditPlan.text(pool, component.getNameIndex() & 0xFFFF);
                    if (name != null) {
                        names.add(name);
                    }
                }
            }
        }
        return names;
    }

    /** The texts the {@code CONSTANT_String_info} entries of the file spell. */
    static List<String> stringsOf(ClassFileEntry entry) {
        List<String> names = new java.util.ArrayList<String>();
        List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        for (ConstantPoolItem item : pool) {
            if (item instanceof StringInfo string) {
                int index = string.getStringIndex() & 0xFFFF;
                if (index >= 1 && index <= pool.size()
                        && pool.get(index - 1) instanceof annotate4j.classfile.structure.constantpool.Utf8Info utf8) {
                    names.add(utf8.getBytesStr());
                }
            }
        }
        return names;
    }
}
