package annotate4j.classfile.dump;

import annotate4j.classfile.structure.annotation.EntrySize;
import annotate4j.core.bin.dump.OutputStreamBuilder;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.core.bin.utils.AnnotationHelper;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.util.List;

/**
 * Writes a {@link annotate4j.classfile.structure.ClassFile} that was loaded with
 * {@code EntrySizeSupportLoader}: the dump-side counterpart of its list element hook.
 * <p>
 * The constant pool keeps a {@code null} placeholder for every position of a multi-position
 * entry that does not carry the entry itself (the second position of a
 * {@code CONSTANT_Long_info}). Such a placeholder occupies a position but has no bytes, so
 * it is skipped here — the entry is written at its own position. Any other {@code null}, one
 * that no neighbouring multi-position entry covers, is passed on to the default path and
 * keeps the null contract of {@code OutputStreamBuilder}.
 *
 * @author Eugene Savin
 */
public class EntrySizeDumpBuilder extends OutputStreamBuilder {

    public EntrySizeDumpBuilder(OutputStream out) {
        super(out);
    }

    @Override
    protected void writeListElement(Field f, List list, int index) throws IOException, FieldWriteException {
        if (isPlaceholder(list, index)) {
            return;
        }
        super.writeListElement(f, list, index);
    }

    /**
     * True when the element at {@code index} is the {@code null} placeholder of a
     * multi-position entry: the first entry found before or after it declares, through
     * {@code EntrySize}, positions that cover {@code index}. A {@code null} that no entry
     * covers is an ordinary null element.
     */
    static boolean isPlaceholder(List list, int index) {
        if (list.get(index) != null) {
            return false;
        }
        // the entry itself may sit before its placeholders (@EntrySize(2, 1)) or between
        // them (@EntrySize(3, 2)), so both directions are examined
        return coveredByEntry(list, index, -1) || coveredByEntry(list, index, 1);
    }

    /** Walks from {@code index} in one direction up to the first non-null entry and asks whether it covers {@code index}. */
    private static boolean coveredByEntry(List list, int index, int direction) {
        for (int j = index + direction; j >= 0 && j < list.size(); j += direction) {
            Object neighbour = list.get(j);
            if (neighbour == null) {
                continue;
            }
            EntrySize entrySize = AnnotationHelper.getClassAnnotationOrNull(neighbour.getClass(), EntrySize.class);
            if (entrySize == null || entrySize.value() < entrySize.index()) {
                return false;
            }
            int firstPosition = j - (entrySize.index() - 1);
            return index >= firstPosition && index < firstPosition + entrySize.value();
        }
        return false;
    }
}
