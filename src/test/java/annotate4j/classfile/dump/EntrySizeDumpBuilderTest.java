package annotate4j.classfile.dump;

import annotate4j.classfile.structure.annotation.EntrySize;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.DoubleInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.Arrays;
import java.util.List;

/**
 * The placeholder rule of {@code EntrySizeDumpBuilder}: a {@code null} is a placeholder
 * exactly when a neighbouring multi-position entry covers its position.
 *
 * @author Eugene Savin
 */
public class EntrySizeDumpBuilderTest {

    /** A hypothetical three-position entry carrying its object in the middle position. */
    @EntrySize(value = 3, index = 2)
    public static class Triple extends ConstantPoolItem {
    }

    @Test
    public void testTheSecondPositionOfATwoSlotEntryIsAPlaceholder() {
        // @EntrySize(2, 1): the entry, then one placeholder
        List<Object> pool = Arrays.asList(new DoubleInfo(), null, new Utf8Info());
        Assert.assertTrue(EntrySizeDumpBuilder.isPlaceholder(pool, 1));
        Assert.assertFalse(EntrySizeDumpBuilder.isPlaceholder(pool, 0), "the entry itself is not a placeholder");
        Assert.assertFalse(EntrySizeDumpBuilder.isPlaceholder(pool, 2));
    }

    @Test
    public void testPlaceholdersBeforeAndAfterTheEntryAreRecognized() {
        // @EntrySize(3, 2): a placeholder, the entry, a placeholder
        List<Object> pool = Arrays.asList(null, new Triple(), null, new Utf8Info());
        Assert.assertTrue(EntrySizeDumpBuilder.isPlaceholder(pool, 0));
        Assert.assertTrue(EntrySizeDumpBuilder.isPlaceholder(pool, 2));
        Assert.assertFalse(EntrySizeDumpBuilder.isPlaceholder(pool, 1));
        Assert.assertFalse(EntrySizeDumpBuilder.isPlaceholder(pool, 3));
    }

    @Test
    public void testAnOrdinaryNullIsNotAPlaceholder() {
        // no neighbouring entry covers the null: the default path rejects it
        Assert.assertFalse(EntrySizeDumpBuilder.isPlaceholder(Arrays.asList(new Utf8Info(), null), 1));
        Assert.assertFalse(EntrySizeDumpBuilder.isPlaceholder(Arrays.asList(null, new Utf8Info()), 0));
        Assert.assertFalse(EntrySizeDumpBuilder.isPlaceholder(Arrays.asList(null, null), 1));
        // a placeholder that would reach beyond the positions of the entry is not covered
        Assert.assertFalse(EntrySizeDumpBuilder.isPlaceholder(Arrays.asList(new DoubleInfo(), null, null), 2));
    }
}
