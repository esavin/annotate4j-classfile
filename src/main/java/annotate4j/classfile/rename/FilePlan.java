package annotate4j.classfile.rename;

import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * What the plan changes in one class file (section 4.5 of the plan): the texts that are
 * changed in place, and the sites that are pointed at another entry or at another name.
 * A site is named by its position among the sites of the file, never by an object of the
 * model, so that one and the same plan is applied to the model of the space and to a
 * copy of it — the rehearsal of the final state applies the plan to a copy before the
 * first mutation of the model. The changes are made in a fixed order: the texts in place
 * by ascending index, then the sites in the order of the file. Not one byte of a
 * {@code code[]} array and not one {@code attribute_length} changes: an entry is changed
 * in place, or copied at the end of the pool and the site is pointed at the copy.
 *
 * @author Eugene Savin
 */
final class FilePlan {

    /** How a site is written. */
    private enum How {
        /** The site is pointed at the entry of the text. */
        REDIRECT,
        /** The {@code name_index} of the {@code CONSTANT_Class_info} entry is pointed at the entry of the binary name. */
        CLASS_NAME,
        /** The {@code string_index} of a {@code CONSTANT_String_info} entry is pointed at the entry of the adapted text. */
        STRING,
        /** A bootstrap argument is pointed at a copy of the {@code CONSTANT_String_info} entry that keeps the old text. */
        STRING_COPY,
        /** The site is pointed at a copy of a {@code CONSTANT_NameAndType_info} entry with the final name and descriptor. */
        NAME_AND_TYPE_COPY
    }

    /**
     * One site to write.
     *
     * @param position    the position of the site among the sites of the file, from 0
     * @param how         how it is written
     * @param entryIndex  for {@link How#CLASS_NAME} the index of the class entry, for {@link How#STRING_COPY} the index
     *                    of the string entry, both from 1; 0 otherwise
     * @param text        the text the site is to hold, or the text of the copy
     * @param descriptor  for {@link How#NAME_AND_TYPE_COPY} the final descriptor of the copy; {@code null} otherwise
     */
    private record Redirection(int position, How how, int entryIndex, String text, String descriptor) {

        Redirection(int position, How how, int entryIndex, String text) {
            this(position, how, entryIndex, text, null);
        }
    }

    private final ClassFileEntry entry;
    private final String className;
    /** The texts changed in place, by the index of the entry. */
    private final SortedMap<Integer, String> inPlace = new TreeMap<Integer, String>();
    private final List<Redirection> redirections = new ArrayList<Redirection>();
    private int additions;
    private int positions;

    FilePlan(ClassFileEntry entry, String className) {
        this.entry = entry;
        this.className = className;
    }

    /**
     * The class file the plan changes.
     *
     * @return the entry
     */
    ClassFileEntry entry() {
        return entry;
    }

    /**
     * The binary name of the class of the file after the plan.
     *
     * @return the name; the name of the file when its class is not renamed
     */
    String className() {
        return className;
    }

    /**
     * Whether the plan changes anything in the file.
     *
     * @return {@code true} when a text or a site changes
     */
    boolean isChanged() {
        return !inPlace.isEmpty() || !redirections.isEmpty();
    }

    /**
     * How many entries the plan adds to the constant pool of the file.
     *
     * @return the number of entries to add
     */
    int additions() {
        return additions;
    }

    /** Changes the text of an entry in place. */
    void textInPlace(int utf8Index, String text) {
        inPlace.put(utf8Index, text);
    }

    /** The texts changed in place, by the index of the entry; the tests take a change out to see the rehearsal find it. */
    SortedMap<Integer, String> textsInPlace() {
        return inPlace;
    }

    /**
     * Takes the redirection of a site out of the plan: what the tests do to see the
     * rehearsal find the reference the plan forgot to rename.
     *
     * @param position the position of the site among the sites of the file, from 0
     * @return {@code true} when the plan held a redirection of the site and it is out
     */
    boolean dropRedirection(int position) {
        for (int i = 0; i < redirections.size(); i++) {
            if (redirections.get(i).position() == position) {
                redirections.remove(i);
                return true;
            }
        }
        return false;
    }

    /** Points a site at the entry of the text; the entry is one the pool holds or one it gains. */
    void redirect(int position, String text) {
        redirections.add(new Redirection(position, How.REDIRECT, 0, text));
    }

    /** Points the {@code name_index} of a class entry at the entry of the binary name. */
    void className(int position, int classIndex, String name) {
        redirections.add(new Redirection(position, How.CLASS_NAME, classIndex, name));
    }

    /** Points the {@code string_index} of a string entry at the entry of the adapted text. */
    void string(int position, String text) {
        redirections.add(new Redirection(position, How.STRING, 0, text));
    }

    /** Points a bootstrap argument at a copy of the string entry that keeps the text it has. */
    void stringCopy(int position, int stringIndex, String text) {
        redirections.add(new Redirection(position, How.STRING_COPY, stringIndex, text));
    }

    /**
     * Points a consumer of a {@code CONSTANT_NameAndType_info} entry — the
     * {@code name_and_type_index} of a member reference, of a dynamic constant or of
     * a call site, or the {@code method_index} of an {@code EnclosingMethod} attribute —
     * at a copy of the entry that names the member under the final name with the final
     * descriptor. The original stays where it is and keeps what it said: the consumers
     * that keep the member under its name go on reading it.
     *
     * @param position   the position of the site among the sites of the file, from 0
     * @param natIndex   the index of the entry to copy, from 1
     * @param name       the final name of the member
     * @param descriptor the final descriptor of the member
     */
    void nameAndTypeCopy(int position, int natIndex, String name, String descriptor) {
        redirections.add(new Redirection(position, How.NAME_AND_TYPE_COPY, natIndex, name, descriptor));
    }

    /**
     * Says how many entries the plan adds to the pool of the file: what the virtual pool
     * of the planning counted.
     *
     * @param count the number of entries to add
     */
    void additions(int count) {
        additions = count;
    }

    /**
     * How many positions the pool of the file holds after the plan.
     *
     * @param count the positions after the plan
     */
    void positions(int count) {
        positions = count;
    }

    /**
     * How many positions the pool of the file holds after the plan.
     *
     * @return the positions after the plan
     */
    int positions() {
        return positions;
    }

    /**
     * Makes the changes with the editor of the pool of the model the sites belong to.
     *
     * @param editor the editor of the constant pool of the model
     * @param sites  what the linker found in that model: the sites by their position
     */
    void apply(PoolEditor editor, FileSites sites) {
        for (Map.Entry<Integer, String> text : inPlace.entrySet()) {
            editor.setText(text.getKey(), text.getValue());
        }
        Map<Object, Integer> classIndexes = null;
        for (Redirection redirection : redirections) {
            ReferenceSite site = sites.sites().get(redirection.position());
            assert !site.isInstruction() : "the operand of an instruction is a byte of code[] and never changes: " + site.location();
            switch (redirection.how()) {
                case CLASS_NAME -> {
                    if (classIndexes == null) {
                        classIndexes = classIndexes(sites.entry().classFile().getConstantPoolList());
                    }
                    editor.setClassName(classIndexes.get(site.owner()), redirection.text());
                }
                case STRING_COPY -> editor.redirect(site, editor.copyString(redirection.entryIndex(), redirection.text()));
                case NAME_AND_TYPE_COPY -> editor.redirect(site,
                        editor.copyNameAndType(redirection.entryIndex(), redirection.text(), redirection.descriptor()));
                default -> editor.redirect(site, editor.utf8(redirection.text()));
            }
        }
    }

    /** The positions of the class entries of a pool, by the entry object. */
    private static Map<Object, Integer> classIndexes(List<ConstantPoolItem> pool) {
        Map<Object, Integer> indexes = new IdentityHashMap<Object, Integer>();
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof ClassInfo) {
                indexes.put(pool.get(i), i + 1);
            }
        }
        return indexes;
    }
}
