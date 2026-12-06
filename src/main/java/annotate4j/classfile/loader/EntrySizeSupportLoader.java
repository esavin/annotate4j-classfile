package annotate4j.classfile.loader;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.annotation.EntrySize;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.core.bin.exceptions.FieldReadException;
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
 * Two hooks carry the format logic. {@link #addListElement(Field, List, Object)} stores one
 * constant pool entry in the positions it occupies. {@link #readContainerEntry(Class, Field)}
 * checks the boundary of an attribute: every {@code attribute_info} of the model is an
 * element of a {@code List<Attribute>}, and it must consume exactly {@code attribute_length}
 * bytes after its six header bytes (the JVM specification, section 4.7). A mismatch is a
 * managed {@link FieldReadException} that names the attribute, its offset in the stream and
 * both byte counts, so a structure that does not match the class file is reported at the
 * attribute instead of desynchronizing everything that is read after it.
 * <p>
 * The reading itself — size resolution, the truncation and zero-progress detection, the
 * class switch of the entries, the handling of immutable containers — is the generic loop of
 * {@code GenericLoader.readList}. The class used to override {@code readList} with a copy of
 * that loop, which stopped compiling when the loop was refactored and missed every later fix
 * of it.
 *
 * @author Eugene Savin
 */
public class EntrySizeSupportLoader extends InputStreamLoader {

    /**
     * The header every {@code attribute_info} starts with: {@code attribute_name_index} (u2)
     * and {@code attribute_length} (u4).
     */
    private static final int ATTRIBUTE_HEADER_BYTES = 6;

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

    /**
     * Reads one container element and verifies the boundary of an attribute. The position of
     * the stream is taken before and after the element; for an {@link Attribute} the
     * difference must equal {@code 6 + attribute_length}, the header plus the body the
     * attribute declares. The comparison is made on the returned, switched instance and
     * covers the nested attributes of {@code Code} and {@code Record} as well: each one is
     * checked on its own and again as a part of its enclosing attribute. An element of any
     * other type — a constant pool entry, a field, a method — is returned as read. The
     * loader keeps no state between the elements: both positions are local to the call.
     *
     * @param clazz the declared element type of the container
     * @param f     the container field being read
     * @return the element, as the generic loader read and switched it
     * @throws FieldReadException when the bytes read for an attribute differ from
     *                            {@code 6 + attribute_length}
     */
    @Override
    protected Object readContainerEntry(Class clazz, Field f) throws FieldReadException {
        long start = streamPosition();
        Object element = super.readContainerEntry(clazz, f);
        // -1: a loader created over a raw DataInput does not count bytes, there is nothing to compare
        if (start >= 0 && element instanceof Attribute) {
            Attribute attribute = (Attribute) element;
            long read = streamPosition() - start;
            long expected = ATTRIBUTE_HEADER_BYTES + attribute.getAttributeLength();
            if (read != expected) {
                throw new FieldReadException("Attribute '" + attributeName(attribute) + "' (attribute_name_index "
                        + (attribute.getAttributeNameIndex() & 0xFFFF) + ") starts at stream offset " + start
                        + " and declares attribute_length " + attribute.getAttributeLength() + ", so it must occupy "
                        + expected + " bytes with its " + ATTRIBUTE_HEADER_BYTES + "-byte header, but " + read
                        + " bytes were read: either the class file is corrupted or the structure class "
                        + element.getClass().getName() + " does not follow the JVM specification, section 4.7");
            }
        }
        return element;
    }

    /**
     * The name of the attribute as its constant pool spells it: the {@code CONSTANT_Utf8_info}
     * entry the unsigned {@code attribute_name_index} addresses. The reference
     * {@code "#<index>"} when the name can not be resolved — no constant pool was injected
     * into the attribute, or the index leads to no UTF-8 entry — so that a message about a
     * broken class file still tells which attribute it is about.
     */
    private static String attributeName(Attribute attribute) {
        int index = attribute.getAttributeNameIndex() & 0xFFFF;
        List<ConstantPoolItem> constantPoolList = attribute.getConstantPoolList();
        if (constantPoolList != null && index >= 1 && index <= constantPoolList.size()) {
            ConstantPoolItem item = constantPoolList.get(index - 1);
            if (item instanceof Utf8Info) {
                return ((Utf8Info) item).getBytesStr();
            }
        }
        return "#" + index;
    }
}
