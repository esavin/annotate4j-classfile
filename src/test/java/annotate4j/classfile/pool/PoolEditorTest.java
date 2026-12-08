package annotate4j.classfile.pool;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.SharedPoolFixtures;
import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.EightByteNumberInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.utils.ModifiedUtf8;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The operations of the pool editor on one class file (plan task 4.1, items (a), (b),
 * (d), (g) and (i)): a {@code Utf8} entry is reused when the pool holds its bytes and
 * appended at the end of the same list when it does not, and so is a {@code NameAndType}
 * entry by its name and its descriptor; an entry that is read in a role that is not a
 * type is refused for a change in place; a {@code NameAndType} and a {@code String} entry
 * are copied, with the final descriptor and the final text, while the original stays
 * where it is for its other readers; a site is pointed at another entry — never the
 * operand of an instruction — and the roles of the entries follow, as
 * {@code canChangeInPlace} says; an entry whose bytes are not the canonical encoding of
 * its text is not re-encoded by a change that changes nothing; and an operation that is
 * refused takes back what the editor did before it.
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

        // an empty text is an entry like any other
        Assert.assertEquals(editor.utf8(""), size + 3);

        // an operation that fails takes back what the editor did before it: the pool is as it was
        Assert.assertThrows(NullPointerException.class, () -> editor.utf8(null));
        Assert.assertEquals(pool.size(), size, "a refused operation leaves the pool as it found it");
        Assert.assertFalse(editor.isChanged());

        // more than 65 535 bytes: no CONSTANT_Utf8_info structure can hold the text
        Assert.assertThrows(IllegalArgumentException.class, () -> editor.utf8("x".repeat(65536)));
        Assert.assertEquals(pool.size(), size, "the refused text added nothing");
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

        // a text that does not fit a CONSTANT_Utf8_info structure is refused before anything is written, and the
        // refusal takes the change back with it
        Assert.assertThrows(IllegalArgumentException.class, () -> editor.setText(described, "x".repeat(65536)));
        assertUtf8(entry, "Ljava/lang/String;", pool);
        Assert.assertFalse(editor.isChanged(), "the editor is as a fresh one after an operation that failed");
    }

    // ---- (i) an entry whose bytes are not the encoding of its text ----

    @Test
    public void testAnEntryWhoseBytesAreNotTheEncodingOfItsTextIsNotReencodedByANoOp() throws Exception {
        byte[] bytes = ClassFileFixtures.compile("Malformed",
                "public class Malformed {\n    public java.lang.String name;\n}\n", "--release", "8");
        ClassFile model = ClassFileFixtures.load(bytes);
        List<ConstantPoolItem> pool = pool(model);
        int described = field(model, "name").getDescriptorIndex() & 0xFFFF;
        Utf8Info entry = (Utf8Info) pool.get(described - 1);
        Assert.assertEquals(entry.getBytesStr(), "Ljava/lang/String;");

        // the bytes of the entry are replaced by hand: a truncated sequence, an overlong form of two bytes and one of
        // three bytes — each decodes to U+FFFD, and none is the encoding of that character
        byte[][] malformed = {{(byte) 0xC3}, {(byte) 0xC1, (byte) 0x81}, {(byte) 0xE0, (byte) 0x81, (byte) 0x81}};
        for (byte[] notCanonical : malformed) {
            entry.setBytes(notCanonical);
            entry.setLength((short) notCanonical.length);
            Assert.assertEquals(entry.getBytesStr(), "\uFFFD");
            Fixture fixture = fixture(new ClassSpace().addClass("Malformed", model), "Malformed");
            Assert.assertEquals(fixture.sites.roles(described), Set.of(SiteKind.DESCRIPTOR), "the entry is a type alone");
            PoolEditor editor = fixture.editor();
            byte[] written = dump(model);

            // its own text is no change: the bytes are not re-encoded, and the editor is not changed
            editor.setText(described, entry.getBytesStr());
            Assert.assertSame(entry.getBytes(), notCanonical, "the same array of bytes, not a canonical encoding of them");
            Assert.assertEquals(entry.getLength(), (short) notCanonical.length);
            Assert.assertFalse(editor.isChanged());
            Assert.assertEquals(dump(model), written, "the file is written as it was");

            // the canonical encoding of that text is another entry: the malformed one is not taken for it
            int size = pool.size();
            int canonical = editor.utf8("\uFFFD");
            Assert.assertNotEquals(canonical, described, "the malformed entry is not the entry of that text");
            assertUtf8((Utf8Info) pool.get(canonical - 1), "\uFFFD", pool);
            Assert.assertSame(entry.getBytes(), notCanonical);
            Assert.assertEquals(editor.isChanged(), pool.size() != size, "changed when an entry was added, and only then");

            // a real change writes the canonical encoding of the new text
            editor.setText(described, "Ljava/lang/Object;");
            assertUtf8(entry, "Ljava/lang/Object;", pool);
        }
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

    // ---- nameAndType and (g) copyNameAndType ----

    @Test
    public void testNameAndTypeGivesTheEntryOfTheNameAndTheDescriptorOrAppendsOne() throws Exception {
        Fixture fixture = fixture(REFERENCES, "pkg/Caller", "--release", "8");
        ClassFile model = fixture.model;
        List<ConstantPoolItem> pool = pool(model);
        PoolEditor editor = fixture.editor();
        int size = pool.size();
        int written = indexOfNameAndType(model, "value", "()Ljava/lang/String;");
        Assert.assertTrue(written > 0, "the compiler wrote the NameAndType of the call of Callee.value()");

        // a pair the pool holds: the entry is reused
        Assert.assertEquals(editor.nameAndType("value", "()Ljava/lang/String;"), written);
        Assert.assertEquals(pool.size(), size);
        Assert.assertFalse(editor.isChanged());

        // a name the pool does not hold and a descriptor it does not hold: the two texts and the pair
        int added = editor.nameAndType("other", "(Ljava/lang/CharSequence;)I");
        Assert.assertEquals(added, size + 3, "two Utf8 entries, then the NameAndType");
        NameAndTypeInfo entry = (NameAndTypeInfo) pool.get(added - 1);
        Assert.assertEquals(entry.getTag(), 12, "the tag of a CONSTANT_NameAndType_info");
        Assert.assertEquals(text(model, entry.getNameIndex() & 0xFFFF), "other");
        Assert.assertEquals(text(model, entry.getDescriptorIndex() & 0xFFFF), "(Ljava/lang/CharSequence;)I");
        Assert.assertSame(entry.getConstantPoolList(), pool, "the entry knows the pool it belongs to");
        Assert.assertEquals(editor.constantPoolCount(), size + 4);
        Assert.assertEquals(editor.nameAndType("other", "(Ljava/lang/CharSequence;)I"), added, "found again");
        Assert.assertEquals(pool.size(), size + 3, "nothing is added twice");

        // two texts the pool holds in a pair it does not: both entries are reused, the pair alone is added
        int pair = editor.nameAndType("value", "(Ljava/lang/CharSequence;)I");
        Assert.assertEquals(pair, size + 4);
        NameAndTypeInfo combined = (NameAndTypeInfo) pool.get(pair - 1);
        Assert.assertEquals(combined.getNameIndex() & 0xFFFF, indexOfUtf8(model, "value"));
        Assert.assertEquals(combined.getDescriptorIndex() & 0xFFFF, indexOfUtf8(model, "(Ljava/lang/CharSequence;)I"));
        Assert.assertEquals(pool.size(), size + 4);

        // a pair of which a text does not fit a CONSTANT_Utf8_info structure is refused whole
        PoolEditor fresh = fixture.editor();
        Assert.assertThrows(IllegalArgumentException.class, () -> fresh.nameAndType("x".repeat(65536), "I"));
        Assert.assertThrows(IllegalArgumentException.class, () -> fresh.nameAndType("n", "x".repeat(65536)));
        Assert.assertEquals(pool.size(), size + 4, "a refused pair adds nothing, not even one of its texts");
        Assert.assertFalse(fresh.isChanged());

        // a null name or descriptor is refused, and the refusal takes back what the editor did before it
        Assert.assertThrows(NullPointerException.class, () -> editor.nameAndType(null, "I"));
        Assert.assertEquals(pool.size(), size, "the four entries the editor had added are gone");
        Assert.assertFalse(editor.isChanged());
        Assert.assertThrows(NullPointerException.class, () -> fixture.editor().nameAndType("n", null));
        Assert.assertEquals(pool.size(), size);
    }

    @Test
    public void testCopyNameAndTypeTakesTheFinalDescriptorAndLeavesTheOriginalInPlace() throws Exception {
        Fixture fixture = fixture(REFERENCES, "pkg/Caller", "--release", "8");
        ClassFile model = fixture.model;
        List<ConstantPoolItem> pool = pool(model);
        PoolEditor editor = fixture.editor();
        int original = indexOfNameAndType(model, "value", "()Ljava/lang/String;");
        int size = pool.size();

        int copy = editor.copyNameAndType(original, "other", "(Ljava/lang/CharSequence;)I");
        Assert.assertEquals(copy, size + 3, "the name, the descriptor and the copy: three entries");
        NameAndTypeInfo untouched = (NameAndTypeInfo) pool.get(original - 1);
        Assert.assertEquals(text(model, untouched.getNameIndex() & 0xFFFF), "value", "the original keeps its name");
        Assert.assertEquals(text(model, untouched.getDescriptorIndex() & 0xFFFF), "()Ljava/lang/String;",
                "the original keeps its descriptor");
        NameAndTypeInfo theCopy = (NameAndTypeInfo) pool.get(copy - 1);
        Assert.assertEquals(theCopy.getTag(), 12);
        Assert.assertEquals(text(model, theCopy.getNameIndex() & 0xFFFF), "other");
        Assert.assertEquals(text(model, theCopy.getDescriptorIndex() & 0xFFFF), "(Ljava/lang/CharSequence;)I",
                "the copy is born with the descriptor it ends with");
        Assert.assertSame(theCopy.getConstantPoolList(), pool);
        Assert.assertEquals(editor.constantPoolCount(), size + 4);
        Assert.assertTrue(editor.isChanged());

        // the texts are shared with the pool; a copy is a new entry even for a pair the pool holds
        int again = editor.copyNameAndType(original, "other", "(Ljava/lang/CharSequence;)I");
        Assert.assertEquals(again, copy + 1, "one entry: the NameAndType itself");
        Assert.assertEquals(pool.size(), size + 4);

        PoolEditor other = fixture.editor();
        Assert.expectThrows(IllegalStateException.class,
                () -> other.copyNameAndType(model.getThisClassIndex() & 0xFFFF, "a", "B"));
        Assert.expectThrows(IllegalStateException.class, () -> other.copyNameAndType(0, "a", "B"));
        Assert.expectThrows(NullPointerException.class, () -> other.copyNameAndType(original, null, "B"));
        Assert.assertEquals(pool.size(), size + 4, "a refused copy adds nothing");
        Assert.assertFalse(other.isChanged());
    }

    // ---- (d) copyString ----

    @Test
    public void testCopyStringLeavesTheLdcOnTheOriginalStringAndPointsTheBootstrapArgumentAtTheCopy() throws Exception {
        // the record of the fixtures of plan task 1.3: one CONSTANT_String_info, "x;y", is loaded by names() with ldc
        // and is an argument of the bootstrap method of the record
        Fixture fixture = fixture(SharedPoolFixtures.STRING_CLASS, SharedPoolFixtures.stringOfLdcAndBootstrapArgument());
        ClassFile model = fixture.model;
        List<ConstantPoolItem> pool = pool(model);
        int shared = indexOfString(model, SharedPoolFixtures.SHARED_STRING);
        List<ReferenceSite> uses = fixture.sites.stringUses(shared);
        ReferenceSite loaded = the(uses, ReferenceSite::isInstruction);
        ReferenceSite argument = the(uses, site -> !site.isInstruction());
        Assert.assertEquals(argument.field(), "bootstrapArguments");
        Assert.assertEquals(argument.index(), shared);
        int size = pool.size();
        PoolEditor editor = fixture.editor();

        // the operand of the ldc is a byte of code[]: the editor refuses it — before anything is changed, since an
        // operation that fails takes back what the editor did before it — and the code is as it was
        byte[] code = codeOf(model, "names").clone();
        Assert.assertEquals(loaded.index(), shared);
        Assert.expectThrows(IllegalStateException.class, () -> editor.redirect(loaded, shared));
        Assert.assertEquals(codeOf(model, "names"), code, "not a byte of code[] changes");
        Assert.assertFalse(editor.isChanged());

        int copy = editor.copyString(shared, "a;b");
        Assert.assertEquals(copy, size + 2, "the text, then the String entry");
        StringInfo theCopy = (StringInfo) pool.get(copy - 1);
        Assert.assertEquals(theCopy.getTag(), 8, "the tag of a CONSTANT_String_info");
        Assert.assertEquals(text(model, theCopy.getStringIndex() & 0xFFFF), "a;b");
        Assert.assertSame(theCopy.getConstantPoolList(), pool);
        Assert.assertEquals(text(model, ((StringInfo) pool.get(shared - 1)).getStringIndex() & 0xFFFF),
                SharedPoolFixtures.SHARED_STRING, "the original still says x;y");
        Assert.assertEquals(editor.constantPoolCount(), size + 3);

        // the bootstrap argument points at the copy
        editor.redirect(argument, copy);
        BootstrapMethod bootstrap = (BootstrapMethod) argument.owner();
        Assert.assertEquals(bootstrap.getBootstrapArguments().get(argument.element()) & 0xFFFF, copy);

        Assert.assertEquals(codeOf(model, "names"), code, "not a byte of code[] changes");

        // written and read again: names() still loads "x;y", the bootstrap method takes "a;b"
        Fixture again = fixture(SharedPoolFixtures.STRING_CLASS, dump(model));
        List<ReferenceSite> left = again.sites.stringUses(shared);
        Assert.assertEquals(left.size(), 1, "one use is left on the original: " + left);
        Assert.assertTrue(left.get(0).isInstruction());
        List<ReferenceSite> copyUses = again.sites.stringUses(copy);
        Assert.assertEquals(copyUses.size(), 1, "the bootstrap argument alone: " + copyUses);
        Assert.assertEquals(copyUses.get(0).field(), "bootstrapArguments");
        Assert.assertEquals(text(again.model, ((StringInfo) entry(again.model, copy)).getStringIndex() & 0xFFFF), "a;b");
        Assert.assertEquals(text(again.model, ((StringInfo) entry(again.model, shared)).getStringIndex() & 0xFFFF),
                SharedPoolFixtures.SHARED_STRING);

        // no String entry at the index: refused, nothing added
        PoolEditor other = fixture.editor();
        Assert.expectThrows(IllegalStateException.class,
                () -> other.copyString(model.getThisClassIndex() & 0xFFFF, "x"));
        Assert.assertEquals(pool.size(), size + 2);
        Assert.assertFalse(other.isChanged());
    }

    // ---- setClassName ----

    @Test
    public void testSetClassNamePointsTheClassEntryAtTheNameAndLeavesTheOldEntryAlone() throws Exception {
        Fixture fixture = fixture(REFERENCES, "pkg/Caller", "--release", "8");
        ClassFile model = fixture.model;
        List<ConstantPoolItem> pool = pool(model);
        PoolEditor editor = fixture.editor();
        int callee = indexOfClass(model, "pkg/Callee");
        ClassInfo classInfo = (ClassInfo) pool.get(callee - 1);
        int oldName = classInfo.getNameIndex() & 0xFFFF;
        Assert.assertEquals(fixture.sites.roles(oldName), Set.of(SiteKind.CLASS_NAME));
        int size = pool.size();

        // the name the entry already spells: nothing happens
        editor.setClassName(callee, "pkg/Callee");
        Assert.assertEquals(classInfo.getNameIndex() & 0xFFFF, oldName);
        Assert.assertEquals(pool.size(), size);
        Assert.assertFalse(editor.isChanged(), "the same name is no change");

        // another name: the entry points at the Utf8 of that name, the old entry is not touched
        editor.setClassName(callee, "pkg/Renamed");
        Assert.assertEquals(text(model, classInfo.getNameIndex() & 0xFFFF), "pkg/Renamed");
        Assert.assertEquals(classInfo.getNameIndex() & 0xFFFF, indexOfUtf8(model, "pkg/Renamed"));
        Assert.assertEquals(pool.size(), size + 1, "one entry: the text");
        Assert.assertEquals(text(model, oldName), "pkg/Callee", "the old entry stays for whatever else reads it");
        Assert.assertTrue(editor.isChanged());

        // a name the pool already spells: that entry is used
        int runnable = ((ClassInfo) pool.get(indexOfClass(model, "java/lang/Runnable") - 1)).getNameIndex() & 0xFFFF;
        editor.setClassName(callee, "java/lang/Runnable");
        Assert.assertEquals(classInfo.getNameIndex() & 0xFFFF, runnable);
        Assert.assertEquals(pool.size(), size + 1);

        PoolEditor other = fixture.editor();
        Assert.expectThrows(IllegalStateException.class, () -> other.setClassName(pool.size() + 1, "pkg/X"));
        Assert.expectThrows(NullPointerException.class, () -> other.setClassName(callee, null));
        Assert.assertEquals(pool.size(), size + 1);
        Assert.assertFalse(other.isChanged());
    }

    // ---- redirect ----

    @Test
    public void testRedirectPointsASiteAtAnotherEntryAndRefusesWhatItCanNot() throws Exception {
        Fixture fixture = fixture(REFERENCES, "pkg/Caller", "--release", "8");
        ClassFile model = fixture.model;
        List<ConstantPoolItem> pool = pool(model);
        PoolEditor editor = fixture.editor();
        int callee = indexOfClass(model, "pkg/Callee");
        int runnable = indexOfClass(model, "java/lang/Runnable");
        ReferenceSite superClass = the(sites(fixture.sites, model, "superClassIndex"));
        ReferenceSite interface_ = the(sites(fixture.sites, model, "interfaceIndexList"));
        Assert.assertEquals(superClass.index(), callee);
        Assert.assertEquals(interface_.index(), runnable);
        Assert.assertEquals(interface_.element(), 0);

        // a scalar field and an element of a list of indexes
        editor.redirect(superClass, runnable);
        Assert.assertEquals(model.getSuperClassIndex() & 0xFFFF, runnable);
        editor.redirect(interface_, callee);
        Assert.assertEquals(model.getInterfaceIndexList(), List.of((short) callee));
        // the site of the linker is what its walk saw: it is not changed by the editor
        Assert.assertEquals(superClass.index(), callee);
        Assert.assertTrue(editor.isChanged());

        // the linker's site is a snapshot: to point the same place at another entry again, the site must say what the
        // place holds now
        PoolEditor fresh = fixture.editor();
        ReferenceSite interfaceNow = new ReferenceSite(fixture.entry, SiteKind.CLASS_INDEX, model, "interfaceIndexList", 0,
                callee, ReferenceSite.NO_INSTRUCTION, interface_.address());
        fresh.redirect(interfaceNow, runnable);
        Assert.assertEquals(model.getInterfaceIndexList(), List.of((short) runnable));
        Assert.assertTrue(fresh.isChanged());
        // the index the site holds is not a change
        PoolEditor idle = fixture.editor();
        ReferenceSite interfaceIdle = new ReferenceSite(fixture.entry, SiteKind.CLASS_INDEX, model, "interfaceIndexList",
                0, runnable, ReferenceSite.NO_INSTRUCTION, interface_.address());
        idle.redirect(interfaceIdle, runnable);
        Assert.assertFalse(idle.isChanged(), "the index the site holds is not a change");

        // a site another editor redirected does not hold what the linker saw any more: it is refused, not trusted
        Assert.assertEquals(model.getSuperClassIndex() & 0xFFFF, runnable);
        Assert.assertEquals(superClass.index(), callee);
        IllegalStateException stale = Assert.expectThrows(IllegalStateException.class,
                () -> idle.redirect(superClass, callee));
        Assert.assertTrue(stale.getMessage().contains("#" + runnable) && stale.getMessage().contains("#" + callee),
                "the message names the index the site holds and the one the linker saw: " + stale.getMessage());
        Assert.expectThrows(IllegalStateException.class, () -> idle.redirect(superClass, runnable));

        // the entry at the index must be what the kind of the site says
        IllegalStateException wrongKind = Assert.expectThrows(IllegalStateException.class,
                () -> idle.redirect(interfaceIdle, oldNameOf(model, callee)));
        Assert.assertTrue(wrongKind.getMessage().contains("CONSTANT_Class_info"), wrongKind.getMessage());
        Assert.expectThrows(IllegalStateException.class, () -> idle.redirect(interfaceIdle, 0));
        Assert.expectThrows(IllegalStateException.class, () -> idle.redirect(interfaceIdle, pool.size() + 1));
        Assert.expectThrows(IllegalStateException.class, () -> idle.redirect(interfaceIdle, indexOfPlaceholder(model)));
        // a site of another class file
        Fixture other = fixture(REFERENCES, "pkg/Callee", "--release", "8");
        ReferenceSite foreign = the(sites(other.sites, other.model, "superClassIndex"));
        Assert.expectThrows(IllegalArgumentException.class, () -> idle.redirect(foreign, runnable));
        Assert.expectThrows(NullPointerException.class, () -> idle.redirect(null, runnable));
        Assert.assertEquals(model.getSuperClassIndex() & 0xFFFF, runnable, "the first editor's change stands");
        Assert.assertEquals(model.getInterfaceIndexList(), List.of((short) runnable));
        Assert.assertFalse(idle.isChanged());
    }

    @Test
    public void testTheRolesOfAnEntryFollowTheRedirects() throws Exception {
        Fixture fixture = fixture(REFERENCES, "pkg/Caller", "--release", "8");
        ClassFile model = fixture.model;
        PoolEditor editor = fixture.editor();
        int before = pool(model).size();
        int callee = indexOfClass(model, "pkg/Callee");
        ClassInfo classInfo = (ClassInfo) pool(model).get(callee - 1);
        int oldName = classInfo.getNameIndex() & 0xFFFF;
        ReferenceSite className = the(sites(fixture.sites, classInfo, "nameIndex"));
        Assert.assertEquals(className.kind(), SiteKind.CLASS_NAME);
        Assert.assertTrue(editor.canChangeInPlace(oldName), "the name of the class is a type alone");

        // a text nothing reads can not be changed in place: there is no type site to rewrite
        int fresh = editor.utf8("pkg/Renamed");
        Assert.assertFalse(editor.canChangeInPlace(fresh));

        // the name of the class comes to it: now it is a class name and may be changed in place
        editor.redirect(className, fresh);
        Assert.assertEquals(classInfo.getNameIndex() & 0xFFFF, fresh);
        Assert.assertTrue(editor.canChangeInPlace(fresh));
        editor.setText(fresh, "pkg/Other");
        Assert.assertEquals(text(model, classInfo.getNameIndex() & 0xFFFF), "pkg/Other");
        // and the entry the name came from is read by nothing now
        Assert.assertFalse(editor.canChangeInPlace(oldName));

        // a string constant comes to share the entry: it is not a type alone any more
        StringInfo greeting = (StringInfo) pool(model).get(indexOfString(model, "hello") - 1);
        ReferenceSite string = the(sites(fixture.sites, greeting, "stringIndex"));
        editor.redirect(string, fresh);
        Assert.assertEquals(text(model, greeting.getStringIndex() & 0xFFFF), "pkg/Other");
        Assert.assertFalse(editor.canChangeInPlace(fresh));

        // the refusal itself, at the end of the sequence: it takes the sequence back
        IllegalStateException shared = Assert.expectThrows(IllegalStateException.class,
                () -> editor.setText(fresh, "pkg/Third"));
        Assert.assertTrue(shared.getMessage().contains("STRING"), shared.getMessage());
        Assert.assertEquals(text(model, classInfo.getNameIndex() & 0xFFFF), "pkg/Callee",
                "the entry that was refused took the edits before it back");
        Assert.assertEquals(pool(model).size(), before);
        Assert.assertFalse(editor.isChanged());
    }
    @Test
    public void testANameAndTypeChangedInPlaceIsFoundUnderItsNewNameAndUnderItsNewDescriptor() throws Exception {
        Fixture fixture = fixture(REFERENCES, "pkg/Caller", "--release", "8");
        ClassFile model = fixture.model;
        List<ConstantPoolItem> pool = pool(model);
        PoolEditor editor = fixture.editor();
        int original = indexOfNameAndType(model, "value", "()Ljava/lang/String;");
        NameAndTypeInfo nameAndType = (NameAndTypeInfo) pool.get(original - 1);
        int size = pool.size();

        // the name of the pair is redirected to a new text, as the renaming of an exclusive NameAndType does
        ReferenceSite name = the(sites(fixture.sites, nameAndType, "nameIndex"));
        int renamed = editor.utf8("other");
        editor.redirect(name, renamed);
        Assert.assertEquals(text(model, nameAndType.getNameIndex() & 0xFFFF), "other");
        Assert.assertEquals(editor.nameAndType("other", "()Ljava/lang/String;"), original, "found under its new name");
        int added = editor.nameAndType("value", "()Ljava/lang/String;");
        Assert.assertEquals(added, size + 2, "the old pair is gone from the pool: one is added for it");

        // and its descriptor
        ReferenceSite descriptor = the(sites(fixture.sites, nameAndType, "descriptorIndex"));
        int described = editor.utf8("()Ljava/lang/CharSequence;");
        editor.redirect(descriptor, described);
        Assert.assertEquals(editor.nameAndType("other", "()Ljava/lang/CharSequence;"), original,
                "found under its new descriptor");
        int before = pool.size();
        Assert.assertEquals(editor.nameAndType("other", "()Ljava/lang/String;"), before + 1,
                "the pair of the name with the old descriptor is gone too: it is added");
    }

    // ---- fixtures ----

    /** A class that calls a method of another class of the package and implements an interface of the JDK. */
    static final Map<String, String> REFERENCES = Map.of(
            "pkg/Callee.java", """
                    package pkg;

                    public class Callee {
                        public String value() {
                            return null;
                        }
                    }
                    """,
            "pkg/Caller.java", """
                    package pkg;

                    public class Caller extends Callee implements Runnable {
                        public static final String GREETING = "hello";
                        public static long limit = 1234567890123L;

                        public String call(Callee callee) {
                            return callee.value();
                        }

                        public void run() {
                        }
                    }
                    """);

    /** The class files compiled from the sources, loaded into one space; the class is found by its binary name. */
    static Fixture fixture(Map<String, String> sources, String className, String... options) throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(sources, options);
        return fixture(ClassSpace.load(classes), className);
    }

    /** The sites of a file whose owner is the structure and whose field is the field of the model. */
    static List<ReferenceSite> sites(FileSites file, Object owner, String field) {
        List<ReferenceSite> found = new ArrayList<ReferenceSite>();
        for (ReferenceSite site : file.sites()) {
            if (site.owner() == owner && site.field().equals(field)) {
                found.add(site);
            }
        }
        return found;
    }

    /** The one site of a list; the list must hold exactly one. */
    static <T> T the(List<T> sites) {
        return the(sites, site -> true);
    }

    /** The one site of a list that the predicate accepts. */
    static <T> T the(List<T> sites, java.util.function.Predicate<T> which) {
        List<T> found = new ArrayList<T>();
        for (T site : sites) {
            if (which.test(site)) {
                found.add(site);
            }
        }
        Assert.assertEquals(found.size(), 1, "exactly one: " + found);
        return found.get(0);
    }

    /** The model written back with the dumper of the project. */
    static byte[] dump(ClassFile model) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new EntrySizeDumpBuilder(out).dump(model);
        return out.toByteArray();
    }

    /** The code[] of the one Code attribute of the method. */
    static byte[] codeOf(ClassFile model, String name) {
        for (Method method : model.getMethodList()) {
            if (name.equals(text(model, method.getNameIndex() & 0xFFFF))) {
                for (Attribute attribute : method.getAttributeList()) {
                    if (attribute instanceof CodeAttribute code) {
                        return code.getCode();
                    }
                }
            }
        }
        throw new AssertionError("no code of " + name);
    }

    /** The index of the first NameAndType entry whose name and descriptor are the canonical encodings of the texts. */
    static int indexOfNameAndType(ClassFile model, String name, String descriptor) {
        byte[] nameBytes = ModifiedUtf8.encode(name);
        byte[] descriptorBytes = ModifiedUtf8.encode(descriptor);
        for (int i = 0; i < pool(model).size(); i++) {
            if (pool(model).get(i) instanceof NameAndTypeInfo entry) {
                Utf8Info n = (Utf8Info) entry(model, entry.getNameIndex() & 0xFFFF);
                Utf8Info d = (Utf8Info) entry(model, entry.getDescriptorIndex() & 0xFFFF);
                if (Arrays.equals(n.getBytes(), nameBytes) && Arrays.equals(d.getBytes(), descriptorBytes)) {
                    return i + 1;
                }
            }
        }
        return 0;
    }

    private static int oldNameOf(ClassFile model, int classIndex) {
        return ((ClassInfo) entry(model, classIndex)).getNameIndex() & 0xFFFF;
    }

    /** The index of the second position of the long constant of the fixture: the placeholder of a two-position entry. */
    private static int indexOfPlaceholder(ClassFile model) {
        for (int i = 0; i < pool(model).size(); i++) {
            if (pool(model).get(i) instanceof EightByteNumberInfo) {
                Assert.assertNull(pool(model).get(i + 1), "the position after a long or a double constant is a placeholder");
                return i + 2;
            }
        }
        throw new AssertionError("the fixture has a long constant");
    }

    /** One class file by its bytes, added to a space by hand; the class is found by its binary name. */
    static Fixture fixture(String className, byte[] classFile) throws Exception {
        return fixture(new ClassSpace().addClass(className, ClassFileFixtures.load(classFile)), className);
    }

    /** A class of a space, with what the linker found in its base file. */
    static Fixture fixture(ClassSpace space, String className) {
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

    static int indexOfClass(ClassFile model, String name) {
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
