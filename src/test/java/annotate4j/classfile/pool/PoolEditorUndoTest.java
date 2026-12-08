package annotate4j.classfile.pool;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.pool.PoolEditorTest.Fixture;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.ConstantValueAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The undo log of the pool editor (plan task 4.1, item (k), decision D18 of the plan):
 * every operation records how to take its change back before it makes the change, and
 * {@code undo()} takes the changes back in the inverse order of their making. After any
 * sequence of edits the model is what it was when the editor was created — the same list
 * of the pool, the same entry objects, the bytes and the lengths of the entries that were
 * changed in place, the indexes that were redirected, the size of the list and its
 * counter, and the indexes through which the editor finds an entry — and the class file
 * is written as it was. An operation that fails in the middle of a sequence rolls back
 * everything done before it, and nothing of its own.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class PoolEditorUndoTest {

    @Test
    public void testUndoTakesASequenceOfEditsBackInTheInverseOrderAndLeavesTheModelAsItWas() throws Exception {
        Fixture fixture = fixture();
        ClassFile model = fixture.model();
        State before = state(fixture);
        PoolEditor editor = fixture.editor();
        editor.undo();
        Assert.assertFalse(editor.isChanged(), "nothing to take back on a fresh editor");
        Assert.assertEquals(PoolEditorTest.dump(model), before.written());

        int size = PoolEditorTest.pool(model).size();
        edit(editor, fixture);
        Assert.assertTrue(editor.isChanged());
        Assert.assertNotEquals(PoolEditorTest.pool(model).size(), size, "entries were added");
        Assert.assertNotEquals(PoolEditorTest.dump(model), before.written(), "the file was changed");

        editor.undo();
        assertRestored(before, fixture, editor);
        // the indexes of the editor are those of the pool as it is again
        Assert.assertEquals(editor.utf8("()Ljava/lang/String;"), PoolEditorTest.indexOfUtf8(model, "()Ljava/lang/String;"),
                "the entry changed in place is found under its own text again, and nothing was added for it");
        Assert.assertEquals(editor.nameAndType("value", "()Ljava/lang/String;"),
                PoolEditorTest.indexOfNameAndType(model, "value", "()Ljava/lang/String;"));
        Assert.assertEquals(PoolEditorTest.pool(model).size(), before.entries().size());
        // and the roles: an entry that may be changed in place may be again, one that may not is refused again
        int described = PoolEditorTest.indexOfUtf8(model, "()Ljava/lang/String;");
        editor.setText(described, "()Ljava/lang/Object;");
        Assert.assertEquals(((Utf8Info) PoolEditorTest.entry(model, described)).getBytesStr(), "()Ljava/lang/Object;");
        Assert.assertTrue(editor.isChanged(), "the editor may be used again after undo");

        // a second undo takes back what was done since the first, and a third changes nothing
        editor.undo();
        assertRestored(before, fixture, editor);
        editor.undo();
        assertRestored(before, fixture, editor);
    }

    @Test
    public void testAnOperationThatFailsInTheMiddleOfASequenceRollsBackEverythingDoneBeforeIt() throws Exception {
        Fixture fixture = fixture();
        ClassFile model = fixture.model();
        State before = state(fixture);
        int callee = PoolEditorTest.indexOfClass(model, "pkg/Callee");
        int runnable = PoolEditorTest.indexOfClass(model, "java/lang/Runnable");
        int described = PoolEditorTest.indexOfUtf8(model, "()Ljava/lang/String;");
        int nat = PoolEditorTest.indexOfNameAndType(model, "value", "()Ljava/lang/String;");

        // a text that does not fit a CONSTANT_Utf8_info structure, after edits that did
        {
            PoolEditor editor = fixture.editor();
            edit(editor, fixture);
            Assert.assertThrows(IllegalArgumentException.class, () -> editor.utf8("x".repeat(65536)));
            assertRestored(before, fixture, editor);
        }

        // an index that is no entry at all
        {
            PoolEditor editor = fixture.editor();
            edit(editor, fixture);
            Assert.assertThrows(IllegalStateException.class, () -> editor.setText(0, "x"));
            assertRestored(before, fixture, editor);
        }

        // a site that is not what the kind of the site says
        {
            PoolEditor editor = fixture.editor();
            edit(editor, fixture);
            ReferenceSite interfaces = PoolEditorTest.the(PoolEditorTest.sites(fixture.sites(), model, "interfaceIndexList"));
            Assert.assertEquals(interfaces.index(), runnable);
            Assert.assertThrows(IllegalStateException.class, () -> editor.redirect(interfaces, described));
            assertRestored(before, fixture, editor);
        }

        // a site that is stale: the place was redirected after the walk
        {
            PoolEditor editor = fixture.editor();
            edit(editor, fixture);
            ReferenceSite superClass = PoolEditorTest.the(PoolEditorTest.sites(fixture.sites(), model, "superClassIndex"));
            Assert.assertEquals(superClass.index(), callee);
            Assert.assertEquals(model.getSuperClassIndex() & 0xFFFF, PoolEditorTest.indexOfClass(model, "pkg/Caller"));
            Assert.assertThrows(IllegalStateException.class, () -> editor.redirect(superClass, callee));
            assertRestored(before, fixture, editor);
        }

        // a field that can not be written: a list of indexes that does not accept a change
        {
            PoolEditor editor = fixture.editor();
            edit(editor, fixture);
            ReferenceSite interfaces = PoolEditorTest.the(PoolEditorTest.sites(fixture.sites(), model, "interfaceIndexList"));
            Unwritable unwritable = new Unwritable();
            ReferenceSite fixed = new ReferenceSite(fixture.entry(), SiteKind.CLASS_INDEX, unwritable, "indexes", 0, 4,
                    ReferenceSite.NO_INSTRUCTION, interfaces.address());
            IllegalStateException refused = Assert.expectThrows(IllegalStateException.class,
                    () -> editor.redirect(fixed, callee));
            Assert.assertTrue(refused.getMessage().contains("can not be written"), refused.getMessage());
            Assert.assertEquals(unwritable.indexes, List.of((short) 4), "the list is as it was");
            assertRestored(before, fixture, editor);

            // nothing is left in the log: the editor that failed is a fresh one
            int fresh = PoolEditorTest.pool(model).size() + 1;
            Assert.assertEquals(editor.utf8("pkg/Fresh"), fresh);
            editor.undo();
            assertRestored(before, fixture, editor);
        }
    }

    // ---- the edits ----

    /** A sequence that uses every operation of the editor on the fixture. */
    private static void edit(PoolEditor editor, Fixture fixture) {
        ClassFile model = fixture.model();
        int callee = PoolEditorTest.indexOfClass(model, "pkg/Callee");
        int own = PoolEditorTest.indexOfClass(model, "pkg/Caller");
        int described = PoolEditorTest.indexOfUtf8(model, "()Ljava/lang/String;");
        int nat = PoolEditorTest.indexOfNameAndType(model, "value", "()Ljava/lang/String;");
        int greeting = PoolEditorTest.indexOfString(model, "hello");
        ReferenceSite superClass = PoolEditorTest.the(PoolEditorTest.sites(fixture.sites(), model, "superClassIndex"));
        ReferenceSite interfaces = PoolEditorTest.the(PoolEditorTest.sites(fixture.sites(), model, "interfaceIndexList"));
        ReferenceSite constant = PoolEditorTest.the(fixture.sites().sites(),
                site -> site.owner() instanceof ConstantValueAttribute && site.field().equals("constantValueIndex"));

        // an entry is added
        editor.utf8("pkg/Fresh");
        // a text is changed in place: the pair that holds its index names another pair
        editor.setText(described, "()Ljava/lang/CharSequence;");
        Assert.assertEquals(editor.nameAndType("value", "()Ljava/lang/CharSequence;"), nat);
        // a class entry is pointed at another name
        editor.setClassName(callee, "pkg/Renamed");
        Assert.assertEquals(PoolEditorTest.text(model, ((ClassInfo) PoolEditorTest.entry(model, callee)).getNameIndex()),
                "pkg/Renamed");
        // a pair is added, a pair is copied, a string is copied
        editor.nameAndType("count", "I");
        int copy = editor.copyNameAndType(nat, "other", "(I)V");
        Assert.assertNotEquals(copy, nat);
        int string = editor.copyString(greeting, "hi there");
        editor.redirect(constant, string);
        Assert.assertEquals(((ConstantValueAttribute) constant.owner()).getConstantValueIndex() & 0xFFFF, string,
                "the constant of the field points at the copy");
        // sites are pointed at other entries: a scalar, a list, an array
        editor.redirect(superClass, PoolEditorTest.indexOfClass(model, "java/lang/Runnable"));
        editor.redirect(interfaces, callee);
        Assert.assertEquals(model.getSuperClassIndex() & 0xFFFF, PoolEditorTest.indexOfClass(model, "java/lang/Runnable"));
        // the same place again, through a site that says what the place holds now
        ReferenceSite again = now(superClass, PoolEditorTest.indexOfClass(model, "java/lang/Runnable"));
        editor.redirect(again, own);
        Assert.assertEquals(model.getSuperClassIndex() & 0xFFFF, own);
        Indexes indexes = new Indexes();
        editor.redirect(new ReferenceSite(fixture.entry(), SiteKind.CLASS_INDEX, indexes, "indexes", 0, 4,
                ReferenceSite.NO_INSTRUCTION, interfaces.address()), callee);
        editor.redirect(new ReferenceSite(fixture.entry(), SiteKind.CLASS_INDEX, indexes, "indexes", 1, 4,
                ReferenceSite.NO_INSTRUCTION, interfaces.address()), own);
        Assert.assertEquals(indexes.indexes[0] & 0xFFFF, callee);
        Assert.assertEquals(indexes.indexes[1] & 0xFFFF, own);
        Assert.assertEquals(((NameAndTypeInfo) PoolEditorTest.entry(model, nat)).getDescriptorIndex() & 0xFFFF,
                PoolEditorTest.indexOfUtf8(model, "()Ljava/lang/CharSequence;"));
    }

    /** The same site, saying that the place holds another index now. */
    private static ReferenceSite now(ReferenceSite site, int current) {
        return new ReferenceSite(site.entry(), site.kind(), site.owner(), site.field(), site.element(), current,
                site.instructionOffset(), site.address());
    }

    // ---- the state ----

    /** What the model is: the file as it is written, the list of the pool and its entries, the bytes and lengths, the counter. */
    private record State(byte[] written, List<ConstantPoolItem> pool, List<ConstantPoolItem> entries, short count,
                         Map<ConstantPoolItem, byte[]> bytes, Map<ConstantPoolItem, Short> lengths) {

        State(byte[] written, ClassFile model) {
            this(written, PoolEditorTest.pool(model), new java.util.ArrayList<ConstantPoolItem>(PoolEditorTest.pool(model)),
                    model.getConstantPoolCount(),
                    bytes(model), lengths(model));
        }

        static Map<ConstantPoolItem, byte[]> bytes(ClassFile model) {
            Map<ConstantPoolItem, byte[]> bytes = new IdentityHashMap<ConstantPoolItem, byte[]>();
            for (ConstantPoolItem entry : PoolEditorTest.pool(model)) {
                if (entry instanceof Utf8Info utf8) {
                    bytes.put(entry, utf8.getBytes());
                }
            }
            return bytes;
        }

        static Map<ConstantPoolItem, Short> lengths(ClassFile model) {
            Map<ConstantPoolItem, Short> lengths = new IdentityHashMap<ConstantPoolItem, Short>();
            for (ConstantPoolItem entry : PoolEditorTest.pool(model)) {
                if (entry instanceof Utf8Info utf8) {
                    lengths.put(entry, utf8.getLength());
                }
            }
            return lengths;
        }
    }

    private static State state(Fixture fixture) throws Exception {
        return new State(PoolEditorTest.dump(fixture.model()), fixture.model());
    }

    /** The model is the state again: the same objects, the same bytes, the same indexes, the same counter, the same file. */
    private static void assertRestored(State before, Fixture fixture, PoolEditor editor) throws Exception {
        ClassFile model = fixture.model();
        Assert.assertSame(PoolEditorTest.pool(model), before.pool(), "the list of the pool is not replaced");
        Assert.assertEquals(PoolEditorTest.pool(model).size(), before.entries().size(), "the size of the list");
        for (int i = 0; i < before.entries().size(); i++) {
            Assert.assertSame(PoolEditorTest.pool(model).get(i), before.entries().get(i), "the entry #" + (i + 1)
                    + " is the same object");
        }
        for (Map.Entry<ConstantPoolItem, byte[]> entry : before.bytes().entrySet()) {
            Utf8Info utf8 = (Utf8Info) entry.getKey();
            Assert.assertSame(utf8.getBytes(), entry.getValue(), "the bytes of " + utf8.getBytesStr() + " are the same array");
            Assert.assertEquals((int) utf8.getLength(), before.lengths().get(entry.getKey()).intValue(),
                    "the length of " + utf8.getBytesStr());
        }
        Assert.assertEquals(model.getConstantPoolCount(), before.count(), "constant_pool_count of the model");
        Assert.assertEquals(editor.constantPoolCount(), before.count() & 0xFFFF);
        Assert.assertEquals(model.getSuperClassIndex() & 0xFFFF, PoolEditorTest.indexOfClass(model, "pkg/Callee"),
                "the index a site held before it was redirected twice");
        Assert.assertEquals(model.getInterfaceIndexList().size(), 1);
        Assert.assertEquals(model.getInterfaceIndexList().get(0) & 0xFFFF, PoolEditorTest.indexOfClass(model, "java/lang/Runnable"));
        Assert.assertFalse(editor.isChanged());
        Assert.assertEquals(PoolEditorTest.dump(model), before.written(), "the file is written as it was");
    }

    /** A structure of the test whose list of indexes does not accept a change. */
    private static final class Unwritable {

        private final List<Short> indexes = List.of((short) 4);
    }

    /** A structure of the test that keeps its indexes in a {@code short[]}. */
    private static final class Indexes {

        private final short[] indexes = {4, 4};
    }

    private static Fixture fixture() throws Exception {
        return PoolEditorTest.fixture(PoolEditorTest.REFERENCES, "pkg/Caller", "--release", "8");
    }
}
