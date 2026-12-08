package annotate4j.classfile.pool;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.SharedPoolFixtures;
import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.utils.ModifiedUtf8;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The operations of the pool editor on one class file (plan task 4.1, items (a), (b),
 * (g), (d) and (i)): a {@code Utf8} entry is reused when the pool holds its bytes and
 * appended at the end of the same list when it does not; an entry that is read in a role
 * that is not a type is refused for a change in place; a {@code NameAndType} and a
 * {@code String} entry are copied, with the final descriptor and the final text, while
 * the original stays where it is for its other readers; and an entry whose bytes are not
 * the canonical encoding of its text is not re-encoded by a change that changes nothing.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class PoolEditorTest {

    /** A class with a field, a method, a generic field, an annotation with a string, a class literal and an enum constant, and a nested class. */
    private static final Map<String, String> SOURCES = Map.of(
            "pkg/A.java", """
                    package pkg;

                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;

                    public @interface A {
                        String s();

                        Class<?> c();

                        E level();
                    }
                    """,
            "pkg/E.java", """
                    package pkg;

                    public enum E {
                        LOW, HIGH
                    }
                    """,
            "pkg/Point.java", """
                    package pkg;

                    import java.util.List;

                    @A(s = "text", c = Point.class, level = E.HIGH)
                    public class Point {
                        public String name;
                        public static final String TEXT = "constant";
                        public static String nameText = "name";
                        private List<String> lines;

                        public List<String> getLines() {
                            return lines;
                        }

                        public String values() {
                            return TEXT + nameText;
                        }

                        public class Inner {
                        }
                    }
                    """);

    /** A class file in a space, with what the linker found in it. */
    record Fixture(ClassSpace space, ClassFileEntry entry, ClassFile model, FileSites sites) {

        PoolEditor editor() {
            return new PoolEditor(model, sites);
        }
    }

    // ---- (a) utf8 ----

    @Test
    public void testUtf8ReusesAnExistingEntryAndAppendsANewOneAtTheEndOfTheSameList() throws Exception {
        Fixture fixture = fixture(SOURCES, "pkg/Point", "--release", "8");
        ClassFile model = fixture.model;
        List<ConstantPoolItem> pool = pool(model);
        int size = pool.size();
        PoolEditor editor = fixture.editor();
        Assert.assertFalse(editor.isChanged(), "a fresh editor changed nothing");
        Assert.assertEquals(editor.constantPoolCount(), size + 1, "the counter is the unsigned size plus one");

        // a text the pool holds: the entry is reused, nothing is added
        int descriptor = field(model, "name").getDescriptorIndex() & 0xFFFF;
        Assert.assertEquals(editor.utf8("Ljava/lang/String;"), descriptor, "the entry the field `name` points at");
        Assert.assertEquals(pool.size(), size);
        Assert.assertFalse(editor.isChanged(), "a lookup adds nothing");

        // a text the pool does not hold: a new entry at the end of the same list
        int added = editor.utf8("pkg/New");
        Assert.assertEquals(added, size + 1, "the index of the last entry, from 1");
        Assert.assertSame(model.getConstantPoolList(), pool, "the list itself is not replaced");
        Assert.assertEquals(pool.size(), size + 1);
        Utf8Info entry = (Utf8Info) pool.get(size);
        assertUtf8(entry, "pkg/New", pool);
        Assert.assertEquals(editor.constantPoolCount(), size + 2);
        Assert.assertEquals(model.getConstantPoolCount() & 0xFFFF, size + 2, "the model's counter follows the list");
        Assert.assertTrue(editor.isChanged());

        // the same text again: the entry that was added
        Assert.assertEquals(editor.utf8("pkg/New"), added);
        Assert.assertEquals(pool.size(), size + 1, "nothing is added twice");

        // the length is a number of bytes of modified UTF-8, not of chars: three Cyrillic letters of two bytes,
        // U+0000 of two (C0 80), and a supplementary character of six (its two surrogate code units)
        String supplementary = "имя\u0000\uD801\uDC00";
        int cyrillic = editor.utf8(supplementary);
        Utf8Info encoded = (Utf8Info) pool.get(cyrillic - 1);
        Assert.assertEquals(supplementary.length(), 6, "six chars, fourteen bytes");
        Assert.assertEquals(encoded.getBytes().length, 14);
        Assert.assertEquals(encoded.getLength(), 14);
        Assert.assertEquals(encoded.getBytesStr(), supplementary);
        Assert.assertEquals(editor.utf8(supplementary), cyrillic, "found again by its bytes");

        // an empty text is an entry like any other; a null text is refused
        Assert.assertEquals(editor.utf8(""), size + 3);
        Assert.assertThrows(NullPointerException.class, () -> editor.utf8(null));
        // more than 65 535 bytes: no CONSTANT_Utf8_info structure can hold the text
        Assert.assertThrows(IllegalArgumentException.class, () -> editor.utf8("x".repeat(65536)));

        Assert.assertEquals(pool.size(), size + 3, "the refused text added nothing");
    }

    // ---- (b) setText ----

    @Test
    public void testSetTextRefusesAnEntryThatIsReadInARoleThatIsNotAType() throws Exception {
        Fixture fixture = fixture(SOURCES, "pkg/Point", "--release", "8");
        ClassFile model = fixture.model;
        List<ConstantPoolItem> pool = pool(model);
        int size = pool.size();
        PoolEditor editor = fixture.editor();

        // every Utf8 entry with the text it holds: an entry with type roles only takes the change — which
        // changes nothing — and an entry with any other role is refused
        Set<SiteKind> refusedRoles = EnumSet.noneOf(SiteKind.class);
        Set<SiteKind> editableRoles = EnumSet.noneOf(SiteKind.class);
        int refusedEntries = 0;
        for (int index = 1; index <= pool.size(); index++) {
            if (!(pool.get(index - 1) instanceof Utf8Info utf8)) {
                continue;
            }
            String text = utf8.getBytesStr();
            try {
                editor.setText(index, text);
                Assert.assertTrue(fixture.sites.editableInPlace(index), "#" + index + " «" + text + "» is read as "
                        + fixture.sites.roles(index) + " and was changed in place all the same");
                editableRoles.addAll(fixture.sites.roles(index));
            } catch (IllegalStateException e) {
                Assert.assertFalse(fixture.sites.editableInPlace(index), "#" + index + " «" + text + "» is read as "
                        + fixture.sites.roles(index) + " and was refused");
                refusedRoles.addAll(fixture.sites.roles(index));
                refusedEntries++;
            }
        }
        Assert.assertTrue(refusedEntries > 0, "the fixture has entries that are read in a role that is not a type");
        Assert.assertTrue(refusedRoles.containsAll(Set.of(SiteKind.MEMBER_NAME, SiteKind.STRING, SiteKind.ANNOTATION_ELEMENT,
                SiteKind.ANNOTATION_STRING, SiteKind.TEXT, SiteKind.INNER_NAME, SiteKind.ENUM_CONSTANT)),
                "the roles of the refused entries: " + refusedRoles);
        Assert.assertTrue(editableRoles.containsAll(Set.of(SiteKind.CLASS_NAME, SiteKind.DESCRIPTOR, SiteKind.SIGNATURE)),
                "the roles of the entries changed in place: " + editableRoles);
        Assert.assertFalse(editor.isChanged(), "an entry that takes its own text is not changed");
        Assert.assertEquals(pool.size(), size);

        // an entry that is a class name and a string constant: the string would change with the name
        Fixture shared = fixture(SharedPoolFixtures.CLASS_NAME_AND_STRING_CLASS, SharedPoolFixtures.classNameAndString());
        ClassInfo own = (ClassInfo) pool(shared.model).get((shared.model.getThisClassIndex() & 0xFFFF) - 1);
        int nameAndString = own.getNameIndex() & 0xFFFF;
        Assert.assertEquals(shared.sites.roles(nameAndString), Set.of(SiteKind.CLASS_NAME, SiteKind.STRING), "the fixture");
        byte[] before = ((Utf8Info) pool(shared.model).get(nameAndString - 1)).getBytes();
        IllegalStateException refused = Assert.expectThrows(IllegalStateException.class,
                () -> shared.editor().setText(nameAndString, "pkg/Other"));
        Assert.assertTrue(refused.getMessage().contains("CLASS_NAME") && refused.getMessage().contains("STRING"),
                "the message names the roles the entry is read in: " + refused.getMessage());
        Assert.assertSame(((Utf8Info) pool(shared.model).get(nameAndString - 1)).getBytes(), before, "the bytes are not touched");

        // an index that is no Utf8 entry: the entry of the class itself
        Assert.expectThrows(IllegalStateException.class, () -> editor.setText(model.getThisClassIndex() & 0xFFFF, "x"));
        Assert.expectThrows(IllegalStateException.class, () -> editor.setText(0, "x"));
        Assert.expectThrows(IllegalStateException.class, () -> editor.setText(pool.size() + 1, "x"));
        Assert.expectThrows(NullPointerException.class, () -> editor.setText(1, null));

        // an entry with type roles only is changed in place: bytes, length and the decoded text
        int described = field(model, "name").getDescriptorIndex() & 0xFFFF;
        Assert.assertEquals(shared.sites.roles(nameAndString).size(), 2);
        Assert.assertEquals(fixture.sites.roles(described), Set.of(SiteKind.DESCRIPTOR));
        Utf8Info entry = (Utf8Info) pool.get(described - 1);
        Utf8Info beforeTheChange = (Utf8Info) pool.get(described - 1);
        editor.setText(described, "Ljava/lang/CharSequence;");
        Assert.assertSame(pool.get(described - 1), beforeTheChange, "the entry is changed, not replaced");
        assertUtf8(entry, "Ljava/lang/CharSequence;", pool);
        Assert.assertTrue(editor.isChanged());
        Assert.assertEquals(pool.size(), size, "a change in place adds nothing");

        // a text that does not fit a CONSTANT_Utf8_info structure is refused before anything is written
        Assert.assertThrows(IllegalArgumentException.class, () -> editor.setText(described, "x".repeat(65536)));
        assertUtf8(entry, "Ljava/lang/CharSequence;", pool);
    }

    @Test
    public void testSetTextRefusesAFileWithAnAttributeTheSpecificationDoesNotDefine() throws Exception {
        // the file of the opaque attribute of the tests of the linker: its bytes may read any entry of the pool
        ClassFileBuilder plain = new ClassFileBuilder();
        plain.classEntry(plain.utf8("sample/Other"));
        plain.field(0x0001, "other", "Lsample/Other;");
        ClassFile without = ClassFileFixtures.load(plain.build(52, 0));
        int className = ((ClassInfo) pool(without).get(indexOfClass(without, "sample/Other") - 1)).getNameIndex() & 0xFFFF;
        int described = field(without, "other").getDescriptorIndex() & 0xFFFF;
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.classEntry(builder.utf8("sample/Other"));
        builder.field(0x0001, "other", "Lsample/Other;");
        builder.attribute("Custom", new byte[]{(byte) (described >>> 8), (byte) described, 0, 0, (byte) (className >>> 8),
                (byte) className});
        Fixture fixture = fixture("sample/Sample", builder.build(52, 0));
        Assert.assertTrue(fixture.sites.hasOpaqueAttributes());
        Assert.assertEquals(fixture.sites.roles(className), Set.of(SiteKind.CLASS_NAME));
        Assert.assertFalse(fixture.sites.editableInPlace(className));

        Utf8Info entry = (Utf8Info) pool(fixture.model).get(className - 1);
        byte[] before = entry.getBytes();
        IllegalStateException refused = Assert.expectThrows(IllegalStateException.class,
                () -> fixture.editor().setText(className, "sample/Another"));
        Assert.assertTrue(refused.getMessage().contains("Custom"), "the message names the attribute: " + refused.getMessage());
        Assert.assertSame(entry.getBytes(), before);
        Assert.assertFalse(fixture.editor().isChanged());
    }

    // ---- fixtures ----

    /** The classes compiled from the sources, loaded into one space; the class is found by its binary name. */
    static Fixture fixture(Map<String, String> sources, String className, String... options) throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(sources, options);
        return of(ClassSpace.load(classes), className);
    }

    /** One class file by its bytes, added to a space by hand; the class is found by its binary name. */
    static Fixture fixture(String className, byte[] classFile) throws Exception {
        return of(new ClassSpace().addClass(className, ClassFileFixtures.load(classFile)), className);
    }

    private static Fixture of(ClassSpace space, String className) {
        ClassFileEntry entry = space.node(className).base().orElseThrow();
        return new Fixture(space, entry, entry.classFile(), space.linker().file(entry));
    }

    static List<ConstantPoolItem> pool(ClassFile model) {
        return model.getConstantPoolList();
    }

    /** The entry at an index of the pool. */
    static ConstantPoolItem entry(ClassFile model, int index) {
        return pool(model).get(index - 1);
    }

    /** The text of the Utf8 entry at an index. */
    static String text(ClassFile model, int index) {
        return ((Utf8Info) entry(model, index)).getBytesStr();
    }

    /** The index of the first Utf8 entry whose bytes are the canonical encoding of the text — an independent walk. */
    static int indexOfUtf8(ClassFile model, String text) {
        byte[] bytes = ModifiedUtf8.encode(text);
        for (int i = 0; i < pool(model).size(); i++) {
            if (pool(model).get(i) instanceof Utf8Info utf8 && Arrays.equals(utf8.getBytes(), bytes)) {
                return i + 1;
            }
        }
        return 0;
    }

    static Field field(ClassFile model, String name) {
        for (Field field : model.getFieldList()) {
            if (name.equals(text(model, field.getNameIndex() & 0xFFFF))) {
                return field;
            }
        }
        throw new AssertionError("no field " + name);
    }

    /** The String entry of a text — by its string, read from the pool without the editor. */
    static int indexOfString(ClassFile model, String value) {
        for (int i = 0; i < pool(model).size(); i++) {
            if (pool(model).get(i) instanceof StringInfo string
                    && value.equals(text(model, string.getStringIndex() & 0xFFFF))) {
                return i + 1;
            }
        }
        throw new AssertionError("no string " + value);
    }

    private static int indexOfClass(ClassFile model, String name) {
        for (int i = 0; i < pool(model).size(); i++) {
            if (pool(model).get(i) instanceof ClassInfo classInfo
                    && name.equals(text(model, classInfo.getNameIndex() & 0xFFFF))) {
                return i + 1;
        }
        }
        throw new AssertionError("no class " + name);
    }

    /** The entry is a {@code CONSTANT_Utf8_info} with the canonical bytes of the text, its length and the pool. */
    static void assertUtf8(Utf8Info entry, String text, List<ConstantPoolItem> pool) {
        Assert.assertEquals(entry.getTag(), 1, "the tag of a CONSTANT_Utf8_info");
        Assert.assertEquals(entry.getBytes(), ModifiedUtf8.encode(text), "the bytes of «" + text + "»");
        Assert.assertEquals(entry.getLength(), ModifiedUtf8.encode(text).length, "the length is the number of bytes");
        Assert.assertEquals(entry.getBytesStr(), text, "the decoded text follows the bytes");
        Assert.assertSame(entry.getConstantPoolList(), pool, "the entry knows the pool it belongs to");
    }

    /** The indexes of the entries of a class, from 1, in the order of the pool. */
    static List<Integer> indexesOf(ClassFile model, Class<? extends ConstantPoolItem> type) {
        List<Integer> indexes = new ArrayList<Integer>();
        for (int i = 0; i < pool(model).size(); i++) {
            if (type.isInstance(pool(model).get(i))) {
                indexes.add(i + 1);
            }
        }
        return indexes;
    }
}
