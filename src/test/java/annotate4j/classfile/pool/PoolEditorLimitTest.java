package annotate4j.classfile.pool;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.pool.PoolEditorTest.Fixture;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.StringInfo;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.AbstractList;
import java.util.List;

/**
 * The pool editor at the limits of a constant pool (plan task 4.1, items (e), (h) and (z)
 * of its list): a pool of {@value FullPool#POSITIONS} positions takes no more entries, and
 * a chain of a text and the entry that needs it is refused whole, without half of it left
 * in the pool; an entry is found again through an index and not by walking the pool; and an
 * index above the range of a signed {@code short} — 32 768, the first that is negative, and
 * 65 534, the last a pool holds — goes through a scalar field, a list of indexes and an
 * array of indexes, is written as the {@code u2} it is and read back, while the operands of
 * the {@code ldc} instructions — a {@code u1} in a {@code byte}, 128 and 255 — are sites the
 * linker reports and the editor never rewrites.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class PoolEditorLimitTest {

    // ---- (e) the limit of the pool ----

    @Test
    public void testAFullPoolTakesNoMoreEntriesAndLeavesNoHalfAddedChain() throws Exception {
        byte[] bytes = FullPool.bytes();
        Assert.assertEquals(ClassFileFixtures.u2(bytes, 8), 65535, "the fixture: constant_pool_count is the most a u2 says");
        Fixture full = FullPool.load(bytes);
        ClassFile model = full.model();
        List<ConstantPoolItem> pool = PoolEditorTest.pool(model);
        Assert.assertEquals(pool.size(), FullPool.POSITIONS);
        PoolEditor editor = full.editor();
        Assert.assertEquals(editor.positions(), FullPool.POSITIONS);
        Assert.assertEquals(editor.room(), 0);
        Assert.assertEquals(editor.constantPoolCount(), 65535);
        Assert.assertEquals(model.getConstantPoolCount(), (short) -1,
                "in the model the counter is the signed short of 65 535");

        // what the pool holds is still found, and nothing is added
        Assert.assertEquals(editor.utf8(FullPool.filler(1000)), 1000);
        Assert.assertEquals(editor.nameAndType(FullPool.VALUE, FullPool.NO_ARGS), FullPool.NAME_AND_TYPE);
        editor.requireRoom(0);
        Assert.assertFalse(editor.isChanged());

        // one entry more, or a chain of them: refused, and not the first link of a chain is added
        IllegalStateException noRoom = refused(() -> editor.utf8("fresh"));
        Assert.assertTrue(noRoom.getMessage().contains("65 534"), noRoom.getMessage());
        refused(() -> editor.nameAndType("fresh", FullPool.NO_ARGS));                     // a text and the pair
        refused(() -> editor.nameAndType(FullPool.VALUE, "I"));                           // a text and the pair
        refused(() -> editor.nameAndType("fresh", "I"));                                  // two texts and the pair
        refused(() -> editor.copyNameAndType(FullPool.NAME_AND_TYPE, FullPool.VALUE, FullPool.NO_ARGS));
        refused(() -> editor.copyString(FullPool.FIRST_STRING, FullPool.filler(8)));
        refused(() -> editor.copyString(FullPool.FIRST_STRING, "fresh"));
        refused(() -> editor.requireRoom(1));
        Assert.assertEquals(pool.size(), FullPool.POSITIONS, "nothing half added");
        Assert.assertEquals(editor.constantPoolCount(), 65535);
        Assert.assertEquals(model.getConstantPoolCount(), (short) -1);
        Assert.assertFalse(editor.isChanged());

        // one position left: a chain of two is refused whole, and a single entry takes the position
        ConstantPoolItem last = pool.remove(pool.size() - 1);
        Assert.assertEquals(last.getTag(), 7, "the Class entry of the last position");
        model.setConstantPoolCount((short) (pool.size() + 1));
        Fixture nearlyFull = PoolEditorTest.fixture(new ClassSpace().addClass("sample/Sample", model), "sample/Sample");
        PoolEditor nearly = nearlyFull.editor();
        Assert.assertEquals(nearly.positions(), FullPool.POSITIONS - 1);
        Assert.assertEquals(nearly.room(), 1);
        nearly.requireRoom(1);
        refused(() -> nearly.requireRoom(2));
        refused(() -> nearly.nameAndType("fresh", FullPool.NO_ARGS));
        refused(() -> nearly.copyString(FullPool.FIRST_STRING, "fresh"));
        Assert.assertEquals(pool.size(), FullPool.POSITIONS - 1, "not the text of a chain that can not end is added");
        Assert.assertEquals(nearly.constantPoolCount(), 65534);
        Assert.assertFalse(nearly.isChanged());
        Assert.assertEquals(nearly.utf8("fresh"), FullPool.POSITIONS, "the last position, from 1");
        Assert.assertEquals(nearly.room(), 0);
        Assert.assertEquals(nearly.constantPoolCount(), 65535);
        // refused again, and the refusal takes the entry the editor added back with it
        refused(() -> nearly.utf8("another"));
        Assert.assertEquals(pool.size(), FullPool.POSITIONS - 1, "the editor is as a fresh one after a failed operation");
        Assert.assertFalse(nearly.isChanged());
        Assert.assertThrows(IllegalArgumentException.class, () -> nearly.requireRoom(-1));
    }

    // ---- (h) the lookups ----

    @Test
    public void testAnEntryIsFoundAgainThroughAnIndexAndNotByWalkingThePool() throws Exception {
        Fixture fixture = PoolEditorTest.fixture(PoolEditorTest.REFERENCES, "pkg/Caller", "--release", "8");
        ClassFile model = fixture.model();
        CountingList counting = CountingList.over(model);
        Assert.assertTrue(counting.size() > 20, "the fixture has a pool to walk: " + counting.size() + " entries");
        PoolEditor editor = new PoolEditor(model, fixture.sites());

        // what the lookups must give, found by a walk of the pool made before the counting starts
        int string = PoolEditorTest.indexOfUtf8(model, "Ljava/lang/String;");
        int run = PoolEditorTest.indexOfUtf8(model, "run");
        int pair = PoolEditorTest.indexOfNameAndType(model, "value", "()Ljava/lang/String;");
        Assert.assertTrue(string > 0 && run > 0 && pair > 0, "the fixture holds the three entries");

        // every read of an entry is counted from here on: a lookup inspects the entries that may be the one asked
        // for and no other, whatever their number in the pool is
        counting.accesses = 0;
        int lookups = 0;
        for (int i = 0; i < 200; i++) {
            Assert.assertEquals(editor.utf8("Ljava/lang/String;"), string);
            Assert.assertEquals(editor.utf8("run"), run);
            Assert.assertEquals(editor.nameAndType("value", "()Ljava/lang/String;"), pair);
            lookups += 3;
        }
        Assert.assertFalse(editor.isChanged(), "a lookup adds nothing");
        Assert.assertTrue(counting.accesses <= lookups * 6,
                lookups + " lookups read " + counting.accesses + " entries of a pool of " + counting.size()
                        + ": an entry is found through an index, not by walking the pool up to it");
    }

    // ---- (z) the indexes above the range of a signed short ----

    @Test
    public void testAnIndexAboveTheRangeOfASignedShortGoesThroughEveryKindOfFieldAndBack() throws Exception {
        Fixture fixture = FullPool.load(FullPool.bytes());
        ClassFile model = fixture.model();
        PoolEditor editor = fixture.editor();

        // the operands of the two ldc instructions: a u1 in a byte, 128 and 255, sites of the linker and never
        // rewritten; the refusal comes first, since an operation that fails takes back what the editor did
        // before it
        List<ReferenceSite> loaded = fixture.sites().sites().stream().filter(ReferenceSite::isInstruction).toList();
        Assert.assertEquals(loaded.stream().map(ReferenceSite::index).sorted().toList(), List.of(128, 255),
                "the linker reads the operand as the unsigned byte it is");
        Assert.assertEquals(loaded.stream().map(ReferenceSite::kind).toList(), List.of(SiteKind.CONSTANT_INDEX, SiteKind.CONSTANT_INDEX));
        byte[] code = PoolEditorTest.codeOf(model, "<init>").clone();
        refused(() -> editor.redirect(loaded.get(0), FullPool.SECOND_STRING));
        Assert.assertEquals(PoolEditorTest.codeOf(model, "<init>"), code, "not a byte of code[] changes");
        Assert.assertFalse(editor.isChanged());
        Assert.assertEquals(editor.utf8(FullPool.HIGH_NAME), FullPool.HIGH_UTF8, "32 768: the first index that is a negative short");
        Assert.assertEquals(editor.utf8(FullPool.LAST_NAME), FullPool.LAST_UTF8);

        // a scalar field: the name of the Class entry of java/lang/Object comes to point at the entry of the high
        // index; the class of the file keeps its own name, which is what a space knows it by
        editor.setClassName(FullPool.OBJECT, FullPool.HIGH_NAME);
        ClassInfo object = (ClassInfo) PoolEditorTest.entry(model, FullPool.OBJECT);
        Assert.assertEquals(object.getNameIndex(), (short) FullPool.HIGH_UTF8, "the model keeps the index in a signed short");
        Assert.assertEquals(object.getNameIndex() & 0xFFFF, FullPool.HIGH_UTF8);
        Assert.assertEquals(PoolEditorTest.text(model, FullPool.HIGH_UTF8), FullPool.HIGH_NAME);

        // a scalar field that holds the index of a Class entry
        ReferenceSite superClass = PoolEditorTest.the(PoolEditorTest.sites(fixture.sites(), model, "superClassIndex"));
        editor.redirect(superClass, FullPool.LAST_CLASS);
        Assert.assertEquals(model.getSuperClassIndex(), (short) -2, "65 534 as a signed short");
        Assert.assertEquals(model.getSuperClassIndex() & 0xFFFF, FullPool.LAST_CLASS);

        // a list of indexes
        List<ReferenceSite> interfaces = PoolEditorTest.sites(fixture.sites(), model, "interfaceIndexList");
        Assert.assertEquals(interfaces.size(), 2);
        Assert.assertEquals(interfaces.get(1).index(), FullPool.HIGH_CLASS);
        editor.redirect(interfaces.get(0), FullPool.LAST_CLASS);
        editor.redirect(interfaces.get(1), FullPool.HIGH_CLASS);
        Assert.assertEquals(model.getInterfaceIndexList(),
                List.of((short) FullPool.LAST_CLASS, (short) FullPool.HIGH_CLASS), "the second site already held its index");
        Assert.assertEquals(model.getInterfaceIndexList().get(0) & 0xFFFF, FullPool.LAST_CLASS);
        Assert.assertEquals(model.getInterfaceIndexList().get(1) & 0xFFFF, FullPool.HIGH_CLASS);

        // an array of indexes: a structure of the test, since the model keeps no index in a short[] today
        Indexes indexes = new Indexes();
        ReferenceSite first = new ReferenceSite(fixture.entry(), SiteKind.CLASS_INDEX, indexes, "indexes", 0,
                FullPool.OBJECT, ReferenceSite.NO_INSTRUCTION, interfaces.get(0).address());
        ReferenceSite second = new ReferenceSite(fixture.entry(), SiteKind.CLASS_INDEX, indexes, "indexes", 1,
                FullPool.OBJECT, ReferenceSite.NO_INSTRUCTION, interfaces.get(0).address());
        editor.redirect(first, FullPool.HIGH_CLASS);
        editor.redirect(second, FullPool.LAST_CLASS);
        Assert.assertEquals(indexes.indexes[0], (short) FullPool.HIGH_CLASS);
        Assert.assertEquals(indexes.indexes[1], (short) FullPool.LAST_CLASS);
        Assert.assertEquals(indexes.indexes[0] & 0xFFFF, FullPool.HIGH_CLASS);
        Assert.assertEquals(indexes.indexes[1] & 0xFFFF, FullPool.LAST_CLASS);

        // written and read again: every index is the u2 it was written as
        byte[] written = PoolEditorTest.dump(model);
        Assert.assertEquals(ClassFileFixtures.u2(written, 8), 65535);
        ClassFile again = ClassFileFixtures.load(written);
        Assert.assertEquals(again.getConstantPoolList().size(), FullPool.POSITIONS);
        Assert.assertEquals(again.getConstantPoolCount() & 0xFFFF, 65535);
        Assert.assertEquals(again.getSuperClassIndex() & 0xFFFF, FullPool.LAST_CLASS);
        Assert.assertEquals(again.getInterfaceIndexList().size(), 2);
        Assert.assertEquals(again.getInterfaceIndexList().get(0) & 0xFFFF, FullPool.LAST_CLASS);
        Assert.assertEquals(again.getInterfaceIndexList().get(1) & 0xFFFF, FullPool.HIGH_CLASS);
        Assert.assertEquals(((ClassInfo) PoolEditorTest.entry(again, FullPool.OBJECT)).getNameIndex() & 0xFFFF,
                FullPool.HIGH_UTF8);
        Assert.assertEquals(PoolEditorTest.text(again, FullPool.HIGH_UTF8), FullPool.HIGH_NAME);
        Assert.assertEquals(((ClassInfo) PoolEditorTest.entry(again, FullPool.LAST_CLASS)).getNameIndex() & 0xFFFF,
                FullPool.LAST_UTF8);
        // the ldc instructions go on addressing the two String entries
        Fixture reloaded = PoolEditorTest.fixture(new ClassSpace().addClass("sample/Sample", again), "sample/Sample");
        List<Integer> operands = reloaded.sites().sites().stream().filter(ReferenceSite::isInstruction)
                .map(ReferenceSite::index).sorted().toList();
        Assert.assertEquals(operands, List.of(128, 255));
        Assert.assertEquals(PoolEditorTest.text(reloaded.model(),
                ((StringInfo) PoolEditorTest.entry(reloaded.model(), FullPool.FIRST_STRING)).getStringIndex() & 0xFFFF),
                FullPool.filler(8));
        Assert.assertEquals(PoolEditorTest.text(reloaded.model(),
                ((StringInfo) PoolEditorTest.entry(reloaded.model(), FullPool.SECOND_STRING)).getStringIndex() & 0xFFFF),
                FullPool.filler(8));
    }

    /** A structure of the test that keeps its indexes in a {@code short[]}. */
    private static final class Indexes {

        private final short[] indexes = {(short) FullPool.OBJECT, (short) FullPool.OBJECT};
    }

    /** The pool behind a list that counts how many entries are read through it. */
    private static final class CountingList extends AbstractList<ConstantPoolItem> {

        private final List<ConstantPoolItem> pool;
        private long accesses;

        private CountingList(List<ConstantPoolItem> pool) {
            this.pool = pool;
        }

        /** The model reads its pool through the counting list from now on; the entries keep the list they know. */
        static CountingList over(ClassFile model) {
            CountingList counting = new CountingList(model.getConstantPoolList());
            model.setConstantPoolList(counting);
            return counting;
        }

        @Override
        public ConstantPoolItem get(int index) {
            accesses++;
            return pool.get(index);
        }

        @Override
        public int size() {
            return pool.size();
        }

        @Override
        public boolean add(ConstantPoolItem entry) {
            return pool.add(entry);
        }
    }

    private static IllegalStateException refused(Runnable operation) {
        return Assert.expectThrows(IllegalStateException.class, operation::run);
    }
}
