package annotate4j.classfile.loader;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.annotation.EntrySize;
import annotate4j.core.bin.loader.InputStreamLoader;
import annotate4j.core.bin.utils.AnnotationHelper;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.List;

/**
 * Loads a {@link ClassFile} and keeps the constant pool indexed by its positions in the
 * stream. An entry annotated with {@link EntrySize} occupies more than one position of the
 * pool (a {@code CONSTANT_Long_info} or {@code CONSTANT_Double_info} takes two, see the JVM
 * specification, section 4.4.5), so the loader stores the entry at its declared position and
 * a {@code null} placeholder in each of its other positions. The list holds one element per
 * position and its size equals {@code constant_pool_count - 1} — the size the dumper
 * verifies against the counter before writing.
 * <p>
 * The format logic lives in the {@link #addListElement(Field, List, Object)} hook alone.
 * The reading itself — size resolution, the truncation and zero-progress detection, the
 * class switch of the entries, the handling of immutable containers — is the generic loop of
 * {@code GenericLoader.readList}. The class used to override {@code readList} with a copy of
 * that loop, which stopped compiling when the loop was refactored and missed every later fix
 * of it.
 *
 * @author Eugene Savin
 */
public class EntrySizeSupportLoader extends InputStreamLoader {

    public EntrySizeSupportLoader(InputStream in) {
        super(in, new ClassFile());
    }

    /**
     * Stores one constant pool entry in the positions it occupies: the entry itself at
     * position {@code EntrySize.index()} (counted from 1), {@code null} placeholders in the
     * other positions, and reports the number of positions consumed. An entry without the
     * annotation occupies one position.
     */
    @Override
    protected long addListElement(Field f, List list, Object element) {
        EntrySize entrySize = element == null ? null
                : AnnotationHelper.getClassAnnotationOrNull(element.getClass(), EntrySize.class);
        if (entrySize != null && entrySize.value() >= entrySize.index()) {
            for (int position = 1; position <= entrySize.value(); position++) {
                list.add(position == entrySize.index() ? element : null);
            }
            return entrySize.value();
        }
        list.add(element);
        return 1;
    }
}
