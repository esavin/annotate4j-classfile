package annotate4j.classfile.pool;

import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.utils.ModifiedUtf8;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The editor of the constant pool of one class file (plan task 4.1, section 4.5 of the
 * plan): the one place where an entry of the pool is changed or added, and where an index
 * of the model is pointed at another entry. The renaming mechanism — the edit plan and the
 * {@code Renamer} of the plan's stages 5 and 6 — asks it for every change of a pool; it
 * changes no model on its own, and nothing it does moves an index: an existing entry is
 * changed in place or bypassed by a copy at the end of the pool, so not one byte of a
 * {@code code[]} array is rewritten and not one {@code attribute_length} changes.
 * <p>
 * One instance belongs to one {@link ClassFile}, and is created with the roles of the
 * entries of that file — what the {@linkplain FileSites reference linker} found when it
 * walked it: which fields read a {@code Utf8} entry, and in which role. A text that is
 * read in a role that is not a type can not be changed in place: a string constant that
 * spells the same bytes would change with it. The roles follow the changes of the editor:
 * a site that is pointed at another entry gives its role to that entry and takes it from
 * the one it left.
 * <p>
 * <b>The invariants after every operation.</b> The index of an existing entry does not
 * change. A new entry goes to the end of the list the pool already is — the list is never
 * replaced, since the entries of the pool, the instructions and the context of the
 * validator hold it — and only while the pool holds fewer than {@value #MAX_POSITIONS}
 * entries: a chain of a text and the entry that needs it is refused whole, before its
 * first link is added. {@code constant_pool_count} is one more than the size of that list.
 * A new entry has its tag, a {@code Utf8} entry its {@code length} and its bytes, and every
 * new entry knows the pool it belongs to. A text is found by its bytes: a {@code Utf8}
 * entry whose bytes are not the canonical encoding of the text it decodes to is not taken
 * for that text.
 * <p>
 * <b>Every change can be taken back.</b> An operation records the way back before it
 * changes anything, and {@link #undo()} takes every change of the editor back in the
 * inverse order of their making: the model is what it was when the editor was created — the
 * same list of the pool, the same entry objects, the same bytes, lengths, indexes and
 * counter — and the class file is written as it was. An operation that fails rolls back
 * everything the editor did before it, so that a sequence of edits is all or nothing (decision
 * D18 of the plan). The models are not copied and not swapped: the objects of the model keep
 * their identity through an edit, an undo and an edit again.
 * <p>
 * <b>The lookups do not walk the pool.</b> The editor keeps an index of the {@code Utf8}
 * entries by their decoded text and an index of the {@code NameAndType} entries by their
 * name and their descriptor, built once over the pool; the candidates an index names are
 * told apart by their bytes. The indexes follow every change: a text changed in place
 * moves its entry to the text it now decodes to, and every {@code NameAndType} entry that
 * holds its index to the pair it now names.
 *
 * @author Eugene Savin
 */
public final class PoolEditor {

    /**
     * The most positions a constant pool holds: {@code constant_pool_count} is a {@code u2},
     * and its value is one more than the number of entries, the index 0 being no entry (the
     * JVM specification, section 4.1).
     */
    public static final int MAX_POSITIONS = 0xFFFE;

    /** The tag of a {@code CONSTANT_Utf8_info} entry. */
    private static final byte UTF8 = 1;
    /** The tag of a {@code CONSTANT_Class_info} entry. */
    private static final byte CLASS = 7;
    /** The tag of a {@code CONSTANT_String_info} entry. */
    private static final byte STRING = 8;
    /** The tag of a {@code CONSTANT_NameAndType_info} entry. */
    private static final byte NAME_AND_TYPE = 12;

    /** The names of the tags of the constant pool, for the messages. */
    private static final Map<Byte, String> NAMES = Map.ofEntries(
            Map.entry((byte) 1, "CONSTANT_Utf8_info"), Map.entry((byte) 3, "CONSTANT_Integer_info"),
            Map.entry((byte) 4, "CONSTANT_Float_info"), Map.entry((byte) 5, "CONSTANT_Long_info"),
            Map.entry((byte) 6, "CONSTANT_Double_info"), Map.entry((byte) 7, "CONSTANT_Class_info"),
            Map.entry((byte) 8, "CONSTANT_String_info"), Map.entry((byte) 9, "CONSTANT_Fieldref_info"),
            Map.entry((byte) 10, "CONSTANT_Methodref_info"), Map.entry((byte) 11, "CONSTANT_InterfaceMethodref_info"),
            Map.entry((byte) 12, "CONSTANT_NameAndType_info"), Map.entry((byte) 15, "CONSTANT_MethodHandle_info"),
            Map.entry((byte) 16, "CONSTANT_MethodType_info"), Map.entry((byte) 17, "CONSTANT_Dynamic_info"),
            Map.entry((byte) 18, "CONSTANT_InvokeDynamic_info"), Map.entry((byte) 19, "CONSTANT_Module_info"),
            Map.entry((byte) 20, "CONSTANT_Package_info"));

    /** The fields of the model by class and name: found once, written many times. */
    private static final Map<String, Field> FIELDS = new ConcurrentHashMap<String, Field>();

    /** A name with a descriptor: what a {@code CONSTANT_NameAndType_info} entry says. */
    private record Pair(String name, String descriptor) {
    }

    private final ClassFile file;
    private final FileSites sites;
    private final List<ConstantPoolItem> pool;
    /** How many sites of every kind point at a {@code Utf8} entry, by index of the entry: its roles as they are now. */
    private final Map<Integer, Map<SiteKind, Integer>> roles = new HashMap<Integer, Map<SiteKind, Integer>>();
    /** The {@code Utf8} entries by the text they decode to, by ascending index: the candidates for a text. */
    private final Map<String, List<Integer>> texts = new HashMap<String, List<Integer>>();
    /** The {@code NameAndType} entries by the name and the descriptor they decode to, by ascending index. */
    private final Map<Pair, List<Integer>> pairs = new HashMap<Pair, List<Integer>>();
    /**
     * How many times a {@code NameAndType} entry holds the index of a {@code Utf8} entry — once or twice — by the
     * index of that entry and by the position of the pair.
     */
    private final Map<Integer, Map<Integer, Integer>> holders = new HashMap<Integer, Map<Integer, Integer>>();
    /** The position in the pool of every entry: what re-keys a {@code NameAndType} entry that was pointed elsewhere. */
    private final Map<ConstantPoolItem, Integer> positions = new IdentityHashMap<ConstantPoolItem, Integer>();
    /** The way back of every change, in the order of their making: the undo log of decision D18. */
    private final List<Runnable> log = new ArrayList<Runnable>();
    private boolean changed;

    /**
     * The editor of the constant pool of a class file.
     *
     * @param file  the model of the class file
     * @param sites what the linker found in this class file: the sites and the roles of
     *              every {@code Utf8} entry of its pool
     * @throws IllegalArgumentException when the sites describe another class file
     */
    public PoolEditor(ClassFile file, FileSites sites) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(sites, "sites");
        if (sites.entry().classFile() != file) {
            throw new IllegalArgumentException("the sites describe " + location(sites) + ", not the class file given:"
                    + " the editor needs the roles of the entries of the file it edits");
        }
        this.file = file;
        this.sites = sites;
        this.pool = file.getConstantPoolList();
        countRoles();
        index();
    }

    /**
     * The index of the {@code CONSTANT_Utf8_info} entry whose bytes are the modified UTF-8
     * of the text: the entry the pool holds, or a new one at the end of the pool. An entry
     * is found by its bytes, not by its decoded text — the bytes of a malformed entry are
     * not the encoding of the text they decode to.
     *
     * @param text the text of the entry
     * @return the index of the entry, from 1
     * @throws NullPointerException     when the text is {@code null}
     * @throws IllegalArgumentException when the text needs more than 65 535 bytes, the most
     *                                  the {@code length} of the structure can say
     * @throws IllegalStateException    when the pool is full
     */
    public int utf8(String text) {
        return edit(() -> addText(text));
    }

    private int addText(String text) {
        Objects.requireNonNull(text, "text");
        byte[] bytes = ModifiedUtf8.encode(text);
        int found = findText(text, bytes);
        if (found > 0) {
            return found;
        }
        Utf8Info entry = new Utf8Info();
        entry.setTag(UTF8);
        entry.setBytes(bytes);
        entry.setLength((short) bytes.length);
        entry.setConstantPoolList(pool);
        return append(entry);
    }

    /**
     * The index of the {@code CONSTANT_NameAndType_info} entry that names a member under the
     * name with the descriptor: the entry the pool holds, or a new one at the end of the
     * pool. The name and the descriptor are the final ones: the texts the pool lacks are
     * added first, each as {@link #utf8} adds it, so that the pair never comes to hold a
     * descriptor of its own. A pair is found by the bytes of its two texts.
     *
     * @param name       the name of the member
     * @param descriptor the descriptor of the member
     * @return the index of the entry, from 1
     * @throws NullPointerException     when the name or the descriptor is {@code null}
     * @throws IllegalArgumentException when a text needs more than 65 535 bytes
     * @throws IllegalStateException    when the pool can not hold the texts and the pair
     */
    public int nameAndType(String name, String descriptor) {
        return edit(() -> addPair(name, descriptor));
    }

    private int addPair(String name, String descriptor) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        byte[] nameBytes = ModifiedUtf8.encode(name);
        byte[] descriptorBytes = ModifiedUtf8.encode(descriptor);
        int found = findPair(name, descriptor, nameBytes, descriptorBytes);
        if (found > 0) {
            return found;
        }
        int nameIndex = findText(name, nameBytes);
        int descriptorIndex = findText(descriptor, descriptorBytes);
        // the whole chain is checked before its first link is added
        requireRoom(1 + (nameIndex > 0 ? 0 : 1) + (descriptorIndex > 0 ? 0 : 1));
        if (nameIndex == 0) {
            nameIndex = utf8(name);
        }
        if (descriptorIndex == 0) {
            descriptorIndex = utf8(descriptor);
        }
        return append(nameAndType(nameIndex, descriptorIndex));
    }

    /**
     * A copy of a {@code CONSTANT_NameAndType_info} entry at the end of the pool, with the
     * name and the descriptor given — the final ones. The original stays where it is and
     * keeps its texts: a reference that is to keep naming the member as before points at the
     * original, one that is to name it otherwise at the copy. A copy is always a new entry,
     * even when the pool holds a pair with the same texts; the texts themselves are shared.
     *
     * @param index      the index of the entry to copy, from 1
     * @param name       the name of the member
     * @param descriptor the descriptor of the member
     * @return the index of the copy
     * @throws NullPointerException     when the name or the descriptor is {@code null}
     * @throws IllegalStateException    when the index is no {@code NameAndType} entry, or
     *                                  when the pool can not hold the texts and the copy
     * @throws IllegalArgumentException when a text needs more than 65 535 bytes
     */
    public int copyNameAndType(int index, String name, String descriptor) {
        return edit(() -> copyPair(index, name, descriptor));
    }

    private int copyPair(int index, String name, String descriptor) {
        if (!(entry(index) instanceof NameAndTypeInfo)) {
            throw new IllegalStateException(notAnEntry(index, "a CONSTANT_NameAndType_info entry to copy"));
        }
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        byte[] nameBytes = ModifiedUtf8.encode(name);
        byte[] descriptorBytes = ModifiedUtf8.encode(descriptor);
        int nameIndex = findText(name, nameBytes);
        int descriptorIndex = findText(descriptor, descriptorBytes);
        requireRoom(1 + (nameIndex > 0 ? 0 : 1) + (descriptorIndex > 0 ? 0 : 1));
        if (nameIndex == 0) {
            nameIndex = utf8(name);
        }
        if (descriptorIndex == 0) {
            descriptorIndex = utf8(descriptor);
        }
        return append(nameAndType(nameIndex, descriptorIndex));
    }

    /**
     * A copy of a {@code CONSTANT_String_info} entry at the end of the pool, with the given
     * text. The original stays where it is and keeps its text: an {@code ldc} that loads it
     * goes on loading what it did, since its operand is a byte of {@code code[]}; the uses
     * that are fields of the model — a bootstrap argument, the constant of a field — are
     * pointed at the copy with {@link #redirect}.
     *
     * @param stringInfoIndex the index of the entry to copy, from 1
     * @param text            the text of the copy
     * @return the index of the copy
     * @throws NullPointerException     when the text is {@code null}
     * @throws IllegalStateException    when the index is no {@code String} entry, or when the
     *                                  pool can not hold the text and the copy
     * @throws IllegalArgumentException when the text needs more than 65 535 bytes
     */
    public int copyString(int stringInfoIndex, String text) {
        return edit(() -> copyStringEntry(stringInfoIndex, text));
    }

    private int copyStringEntry(int stringInfoIndex, String text) {
        if (!(entry(stringInfoIndex) instanceof StringInfo)) {
            throw new IllegalStateException(notAnEntry(stringInfoIndex, "a CONSTANT_String_info entry to copy"));
        }
        Objects.requireNonNull(text, "text");
        byte[] bytes = ModifiedUtf8.encode(text);
        int stringIndex = findText(text, bytes);
        requireRoom(1 + (stringIndex > 0 ? 0 : 1));
        if (stringIndex == 0) {
            stringIndex = utf8(text);
        }
        StringInfo copy = new StringInfo();
        copy.setTag(STRING);
        copy.setStringIndex((short) stringIndex);
        copy.setConstantPoolList(pool);
        return append(copy);
    }

    /**
     * Points a {@code CONSTANT_Class_info} entry at the {@code Utf8} entry of the binary
     * name: one the pool holds, or a new one. The entry the class spelled before is left as
     * it is — whatever else reads it goes on reading it; a text that is read as a type and
     * as nothing else may be changed in place instead, with {@link #setText}. The name the
     * entry already decodes to is no change at all: nothing is looked up, nothing is added.
     *
     * @param classIndex the index of the {@code CONSTANT_Class_info} entry, from 1
     * @param name       the binary name of the class
     * @throws NullPointerException  when the name is {@code null}
     * @throws IllegalStateException if the index is no {@code Class} entry
     */
    public void setClassName(int classIndex, String name) {
        edit(() -> {
            className(classIndex, name);
            return null;
        });
    }

    private void className(int classIndex, String name) {
        if (!(entry(classIndex) instanceof ClassInfo classInfo)) {
            throw new IllegalStateException(notAnEntry(classIndex, "a CONSTANT_Class_info entry"));
        }
        Objects.requireNonNull(name, "name");
        if (name.equals(text(classInfo.getNameIndex()))) {
            return;     // the entry already says so: a real no-op
        }
        int from = classInfo.getNameIndex() & 0xFFFF;
        int to = utf8(name);
        if (to != from) {
            point(classInfo, field(ClassInfo.class, "nameIndex"), ReferenceSite.NO_ELEMENT, SiteKind.CLASS_NAME, from, to);
        }
    }

    /**
     * Changes the text of a {@code CONSTANT_Utf8_info} entry in place: its bytes, its
     * length and its decoded text. The entry must be read as a type, or as the name of
     * a member — and as nothing else: a binary name, a descriptor, a signature, or the
     * name that the declarations and the references of one member spell —, and the file
     * must have no attribute the specification does not define, whose bytes may read the
     * entry too. A text the entry already decodes to changes nothing: the entry is not
     * re-encoded, not even when its bytes are not the canonical encoding of the text, and
     * {@link #isChanged()} keeps its answer.
     *
     * @param utf8Index the index of the entry, from 1
     * @param text      the new text
     * @throws NullPointerException     when the text is {@code null}
     * @throws IllegalStateException    when the index is no {@code Utf8} entry, or when the
     *                                  entry may not be changed in place
     * @throws IllegalArgumentException when the text needs more than 65 535 bytes
     */
    public void setText(int utf8Index, String text) {
        edit(() -> {
            changeText(utf8Index, text);
            return null;
        });
    }

    private void changeText(int utf8Index, String text) {
        Objects.requireNonNull(text, "text");
        if (!(entry(utf8Index) instanceof Utf8Info utf8)) {
            throw new IllegalStateException(notAnEntry(utf8Index, "a CONSTANT_Utf8_info entry whose text is to be"
                    + " changed"));
        }
        if (!canChangeInPlace(utf8Index)) {
            throw new IllegalStateException(refused(utf8Index));
        }
        String before = utf8.getBytesStr();
        if (text.equals(before)) {
            return;     // the entry already says so: a real no-op, nothing is re-encoded
        }
        byte[] bytes = ModifiedUtf8.encode(text);
        byte[] bytesBefore = utf8.getBytes();
        short lengthBefore = utf8.getLength();
        Map<Integer, Pair> named = pairsHolding(utf8Index);
        // the way back is recorded before the entry is changed (decision D18)
        log.add(() -> {
            utf8.setBytes(bytesBefore);
            utf8.setLength(lengthBefore);
        });
        utf8.setBytes(bytes);
        utf8.setLength((short) bytes.length);
        // the entry is found under the text it decodes to now, and the pairs that hold its index name another pair
        remove(texts, before, utf8Index);
        put(texts, text, utf8Index);
        for (Map.Entry<Integer, Pair> holder : named.entrySet()) {
            remove(pairs, holder.getValue(), holder.getKey());
            put(pairs, pair(holder.getKey()), holder.getKey());
        }
        changed = true;
    }

    /**
     * The {@code constant_pool_count} of the class file as the unsigned {@code u2} it is: one
     * more than the number of entries the pool holds. The model keeps the counter in a
     * signed {@code short}, where a full pool reads as {@code -1}.
     *
     * @return the counter, from 1 to 65 535
     */
    public int constantPoolCount() {
        return file.getConstantPoolCount() & 0xFFFF;
    }

    /**
     * Points a site — a field of the model that holds an index into the pool — at another
     * entry. The site is the one the linker reported, and it must hold what it held when
     * the linker walked the file; the entry at the new index must be what the kind of the
     * site says an entry at that index is. The operand of an instruction is not a site the
     * editor rewrites: it is a byte of {@code code[]}, which does not change — the entry it
     * addresses is copied, and the instruction goes on addressing the original. The site of
     * the linker is a snapshot of its walk and is not changed by the editor.
     *
     * @param site     the site, from {@link FileSites#sites()} of the file of this editor
     * @param newIndex the index of the entry the site is to hold, from 1
     * @throws NullPointerException  when the site is {@code null}
     * @throws IllegalArgumentException if the site is in another class file
     * @throws IllegalStateException if the site is the operand of an instruction, if there is
     *                               no entry at the index or not one of the kind of the site,
     *                               or if the site was redirected since the linker walked
     */
    public void redirect(ReferenceSite site, int newIndex) {
        edit(() -> {
            redirectTo(site, newIndex);
            return null;
        });
    }

    private void redirectTo(ReferenceSite site, int newIndex) {
        Objects.requireNonNull(site, "site");
        if (site.entry() != sites.entry()) {
            throw new IllegalArgumentException("the site " + site.location() + " is not in " + location(sites)
                    + ": an editor redirects the sites of its own class file");
        }
        if (site.isInstruction()) {
            throw new IllegalStateException("the site " + site.location() + " is the operand of an instruction, a byte"
                    + " of code[]: not a byte of the code changes. The entry it addresses is copied, and the"
                    + " instruction goes on addressing the original");
        }
        ConstantPoolItem target = entry(newIndex);
        if (target == null) {
            throw new IllegalStateException("#" + newIndex + " is not an entry of the pool of " + location(sites)
                    + ": the pool holds " + pool.size() + " entries, and the position past a long or a double constant"
                    + " is no entry");
        }
        if (!accepts(site.kind(), target)) {
            throw new IllegalStateException("#" + newIndex + " of " + location(sites) + " is a " + NAMES.get(target.getTag())
                    + ", and the site " + site.location() + " holds the index of " + article(site.kind()));
        }
        Field field = field(site.owner().getClass(), site.field());
        int current = read(field, site.owner(), site.element());
        if (current != site.index()) {
            throw new IllegalStateException("the site " + site.location() + " holds #" + current + " now, not #"
                    + site.index() + " as the linker saw it: it was redirected after the walk, and the sites of a walk"
                    + " say what it saw. The linker is built for one state of the space, and the sites of the current"
                    + " state come from its linker");
        }
        point(site.owner(), field, site.element(), site.kind(), current, newIndex);
    }

    /**
     * Whether an operation of this editor changed the model: an entry was added, a text
     * was changed in place, a site was pointed at another entry. An operation that changes
     * nothing — a lookup, a text an entry already decodes to, the index a site already
     * holds — leaves the flag as it was; the renaming mechanism marks the class file as
     * changed with the space only when the flag is set.
     *
     * @return {@code true} when the model was changed since the editor was created
     */
    public boolean isChanged() {
        return changed;
    }

    /**
     * The number of entries the pool holds: the size of its list, which is one less than
     * {@link #constantPoolCount()}.
     *
     * @return the positions taken, the placeholders of long and double constants among them
     */
    public int positions() {
        return pool.size();
    }

    /**
     * How many entries can still be added to the pool.
     *
     * @return {@value #MAX_POSITIONS} minus {@link #positions()}
     */
    public int room() {
        return MAX_POSITIONS - pool.size();
    }

    /**
     * Checks that the pool can hold a number of entries that are to be added: the renaming
     * mechanism checks the whole set of its additions before it changes anything, and every
     * operation of the editor checks again for itself.
     *
     * @param additions the number of entries to add
     * @throws IllegalArgumentException when the number is negative
     * @throws IllegalStateException    when the pool can not hold that many entries
     */
    public void requireRoom(int additions) {
        if (additions < 0) {
            throw new IllegalArgumentException(additions + " entries can not be added: a number of entries is not negative");
        }
        if (additions > room()) {
            throw new IllegalStateException("the constant pool of " + location(sites) + " holds " + grouped(pool.size())
                    + " entries, and constant_pool_count is a u2: at most " + grouped(MAX_POSITIONS)
                    + " entries fit in a pool, so " + additions + " more would not fit");
        }
    }

    /** A number with a space between its groups of three digits, the way the specification writes its counts. */
    private static String grouped(int number) {
        String digits = Integer.toString(number);
        StringBuilder grouped = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                grouped.append(' ');
            }
            grouped.append(digits.charAt(i));
        }
        return grouped.toString();
    }

    /**
     * Takes every change of this editor back, in the inverse order of their making: an index
     * a site held, a text an entry had — the very array of bytes and the length it had —,
     * an entry that was added. The model is what it was when the editor was created, object
     * by object, and the class file is written as it was; the indexes and the roles of the
     * editor are built over that model again, and the editor is as a fresh one: it may be
     * used again. An editor that changed nothing, or whose changes were taken back already,
     * has nothing to take back.
     *
     * @throws IllegalStateException if a change could not be taken back; the model is then
     *                               restored as far as the other changes go
     */
    public void undo() {
        RuntimeException failure = rollback();
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Runs an operation of the editor: when it fails for any reason, everything the editor
     * did before is taken back and the failure is thrown on — a sequence of edits is all or
     * nothing (decision D18 of the plan).
     */
    private <T> T edit(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (RuntimeException e) {
            RuntimeException failure = rollback();
            if (failure != null) {
                e.addSuppressed(failure);
            }
            throw e;
        }
    }

    /** The undo log played from its end; what could not be taken back, or {@code null}. */
    private RuntimeException rollback() {
        RuntimeException failure = null;
        for (int i = log.size() - 1; i >= 0; i--) {
            try {
                log.get(i).run();
            } catch (RuntimeException e) {
                // the other changes are taken back all the same, and this failure is reported
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        log.clear();
        index();
        countRoles();
        changed = false;
        return failure;
    }

    /** Counts the roles of every {@code Utf8} entry from the walk of the linker: the roles as the file was walked. */
    private void countRoles() {
        roles.clear();
        for (ReferenceSite site : sites.sites()) {
            // the linker gives a role to a site only when a Utf8 entry is at its index
            if (site.kind().isUtf8Role() && entry(site.index()) instanceof Utf8Info) {
                roles.computeIfAbsent(site.index(), key -> new EnumMap<SiteKind, Integer>(SiteKind.class))
                        .merge(site.kind(), 1, Integer::sum);
            }
        }
    }

    // ---- the changes ----

    /** Points the field of a structure at another index; the role and the pair of the site follow. */
    private void point(Object owner, Field field, int element, SiteKind kind, int from, int to) {
        if (from == to) {
            return;     // the index the site holds is not a change
        }
        Integer at = positions.get(owner);
        boolean named = owner instanceof NameAndTypeInfo && at != null;
        Pair before = named ? pair(at) : null;
        // the way back is recorded before the index is written (decision D18)
        log.add(() -> write(field, owner, element, from));
        try {
            write(field, owner, element, to);
        } catch (RuntimeException e) {
            log.remove(log.size() - 1);        // nothing was written: there is nothing to take back here
            throw e;
        }
        if (kind.isUtf8Role()) {
            move(kind, from, to);
        }
        if (named) {
            // the NameAndType entry holds the index of another text now: it names another pair
            remove(pairs, before, at);
            put(pairs, pair(at), at);
            release(from, at);
            hold(to, at);
        }
        changed = true;
    }

    /** A role leaves the entry at {@code from} and comes to the entry at {@code to}. */
    private void move(SiteKind kind, int from, int to) {
        Map<SiteKind, Integer> left = roles.get(from);
        if (left != null && left.merge(kind, -1, Integer::sum) <= 0) {
            left.remove(kind);
            if (left.isEmpty()) {
                roles.remove(from);
            }
        }
        roles.computeIfAbsent(to, key -> new EnumMap<SiteKind, Integer>(SiteKind.class)).merge(kind, 1, Integer::sum);
    }

    /** Puts an entry at the end of the pool, when it fits: the list stays the one every holder of the pool knows. */
    private int append(ConstantPoolItem entry) {
        requireRoom(1);
        int position = pool.size() + 1;
        // the way back is recorded before the entry is added (decision D18)
        log.add(() -> {
            if (pool.size() == position) {
                pool.remove(position - 1);
                file.setConstantPoolCount((short) (pool.size() + 1));
            }
        });
        try {
            pool.add(entry);
        } catch (UnsupportedOperationException e) {
            throw new IllegalStateException("the constant pool of " + location(sites) + " can not be changed: its list is a "
                    + pool.getClass().getName(), e);
        }
        file.setConstantPoolCount((short) (pool.size() + 1));
        positions.put(entry, position);
        if (entry instanceof Utf8Info utf8) {
            put(texts, utf8.getBytesStr(), position);
        } else if (entry instanceof NameAndTypeInfo) {
            put(pairs, pair(position), position);
            hold(position);
        }
        changed = true;
        return position;
    }

    private NameAndTypeInfo nameAndType(int nameIndex, int descriptorIndex) {
        NameAndTypeInfo entry = new NameAndTypeInfo();
        entry.setTag(NAME_AND_TYPE);
        entry.setNameIndex((short) nameIndex);
        entry.setDescriptorIndex((short) descriptorIndex);
        entry.setConstantPoolList(pool);
        return entry;
    }

    /** The index a field holds, read as the unsigned {@code u2} it is. */
    private static int read(Field field, Object owner, int element) {
        Object value = value(field, owner);
        if (value instanceof Short scalar) {
            if (element != ReferenceSite.NO_ELEMENT) {
                throw new IllegalStateException("the field " + field.getName() + " of " + owner.getClass().getName()
                        + " is one index, not a list: there is no element " + element);
            }
            return scalar & 0xFFFF;
        }
        if (value instanceof short[] scalars) {
            if (element < 0 || element >= scalars.length) {
                throw noElement(field, owner, element);
            }
            return scalars[element] & 0xFFFF;
        }
        if (value instanceof List<?> list) {
            if (element < 0 || element >= list.size()) {
                throw noElement(field, owner, element);
            }
            if (list.get(element) instanceof Short scalar) {
                return scalar & 0xFFFF;
            }
            throw new IllegalStateException("the element " + element + " of the field " + field.getName() + " of "
                    + owner.getClass().getName() + " is no index into the constant pool: it is " + list.get(element));
        }
        throw new IllegalStateException("the field " + field.getName() + " of " + owner.getClass().getName()
                + " holds no index into the constant pool: it is " + (value == null ? "null" : value.getClass().getName()));
    }

    /** Writes an index into the field: a signed {@code short} of the width of a {@code u2}. */
    private static void write(Field field, Object owner, int element, int index) {
        Object value = value(field, owner);
        try {
            if (value instanceof Short) {
                field.set(owner, (short) index);
            } else if (value instanceof short[] scalars) {
                scalars[element] = (short) index;
            } else if (value instanceof List) {
                @SuppressWarnings("unchecked")
                List<Short> list = (List<Short>) value;
                list.set(element, (short) index);
            }
        } catch (IllegalAccessException | UnsupportedOperationException | IndexOutOfBoundsException e) {
            throw new IllegalStateException("the field " + field.getName() + " of " + owner.getClass().getName()
                    + " can not be written: " + e, e);
        }
    }

    private static Object value(Field field, Object owner) {
        try {
            return field.get(owner);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("the field " + field.getName() + " of " + owner.getClass().getName()
                    + " can not be read", e);
        }
    }

    private static IllegalStateException noElement(Field field, Object owner, int element) {
        return new IllegalStateException("the field " + field.getName() + " of " + owner.getClass().getName()
                + " has no element " + element);
    }

    /** The field of the model by name, in the class of the owner or in a class above it. */
    private static Field field(Class<?> owner, String name) {
        return FIELDS.computeIfAbsent(owner.getName() + "#" + name, key -> {
            for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
                try {
                    Field field = type.getDeclaredField(name);
                    if (Modifier.isStatic(field.getModifiers())) {
                        break;
                    }
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException e) {
                    // the class above may declare it
                }
            }
            throw new IllegalStateException("the model has no field " + name + " in " + owner.getName()
                    + " or in a class above it");
        });
    }

    // ---- the indexes ----

    /** Builds the indexes over the pool as it is: its texts, its pairs and the pairs that hold the index of a text. */
    private void index() {
        texts.clear();
        pairs.clear();
        holders.clear();
        positions.clear();
        for (int i = 0; i < pool.size(); i++) {
            ConstantPoolItem entry = pool.get(i);
            if (entry == null) {
                continue;       // the placeholder of a long or a double constant
            }
            int position = i + 1;
            positions.put(entry, position);
            if (entry instanceof Utf8Info utf8) {
                put(texts, utf8.getBytesStr(), position);
            } else if (entry instanceof NameAndTypeInfo) {
                put(pairs, pair(position), position);
                hold(position);
            }
        }
    }

    /** The {@code Utf8} entry with these bytes among the entries that decode to the text, or 0 when there is none. */
    private int findText(String text, byte[] bytes) {
        List<Integer> candidates = texts.get(text);
        if (candidates == null) {
            return 0;
        }
        for (int position : candidates) {
            if (isText((short) position, bytes)) {
                return position;
            }
        }
        return 0;
    }

    /**
     * The {@code NameAndType} entry whose two texts have these bytes, or 0 when there is none.
     * The index names the entries that decode to the texts; the bytes tell a malformed entry apart.
     */
    private int findPair(String name, String descriptor, byte[] nameBytes, byte[] descriptorBytes) {
        List<Integer> candidates = pairs.get(new Pair(name, descriptor));
        if (candidates == null) {
            return 0;
        }
        for (int position : candidates) {
            NameAndTypeInfo entry = (NameAndTypeInfo) pool.get(position - 1);
            if (isText(entry.getNameIndex(), nameBytes) && isText(entry.getDescriptorIndex(), descriptorBytes)) {
                return position;
            }
        }
        return 0;
    }

    /** What the {@code NameAndType} entry at a position names: the texts its two indexes lead to. */
    private Pair pair(int position) {
        NameAndTypeInfo entry = (NameAndTypeInfo) pool.get(position - 1);
        return new Pair(text(entry.getNameIndex()), text(entry.getDescriptorIndex()));
    }

    /** Notes that the {@code NameAndType} entry at a position holds the index of each of the texts it leads to. */
    private void hold(int position) {
        NameAndTypeInfo entry = (NameAndTypeInfo) pool.get(position - 1);
        for (short index : new short[]{entry.getNameIndex(), entry.getDescriptorIndex()}) {
            if (text(index) != null) {
                hold(index & 0xFFFF, position);
            }
        }
    }

    /** Notes that the {@code NameAndType} entry at a position holds the index of the {@code Utf8} entry at another. */
    private void hold(int utf8Index, int position) {
        holders.computeIfAbsent(utf8Index, key -> new LinkedHashMap<Integer, Integer>()).merge(position, 1, Integer::sum);
    }

    /** The {@code NameAndType} entry at a position holds the index of the {@code Utf8} entry at another once less. */
    private void release(int utf8Index, int position) {
        Map<Integer, Integer> holding = holders.get(utf8Index);
        if (holding != null && holding.merge(position, -1, Integer::sum) <= 0) {
            holding.remove(position);
            if (holding.isEmpty()) {
                holders.remove(utf8Index);
            }
        }
    }

    /** The pairs of the {@code NameAndType} entries that hold the index of a {@code Utf8} entry, by their position. */
    private Map<Integer, Pair> pairsHolding(int utf8Index) {
        Map<Integer, Pair> named = new LinkedHashMap<Integer, Pair>();
        Map<Integer, Integer> holding = holders.get(utf8Index);
        if (holding != null) {
            for (int position : holding.keySet()) {
                named.put(position, pair(position));
            }
        }
        return named;
    }

    private static <K> void put(Map<K, List<Integer>> index, K key, int position) {
        List<Integer> positions = index.computeIfAbsent(key, k -> new ArrayList<Integer>());
        int at = Collections.binarySearch(positions, position);
        if (at < 0) {
            positions.add(-at - 1, position);
        }
    }

    private static <K> void remove(Map<K, List<Integer>> index, K key, int position) {
        List<Integer> positions = index.get(key);
        if (positions != null) {
            positions.remove(Integer.valueOf(position));
            if (positions.isEmpty()) {
                index.remove(key);
            }
        }
    }

    // ---- the roles ----

    /**
     * Whether {@link #setText} would change the {@code Utf8} entry at the index in place:
     * the entry is read as a type and as nothing else — a binary name, a descriptor or a
     * signature, by at least one site — and the file has no attribute the specification does
     * not define. The roles are the ones the entry is read in now: a site the editor pointed
     * at the entry gave the entry its role, and a site it pointed away took its role from it.
     * This is the question {@code setText} refuses, asked without a refusal: an operation
     * that fails takes back what the editor did before it.
     *
     * @param utf8Index the index of the entry, from 1
     * @return {@code true} when the entry may be changed in place
     */
    public boolean canChangeInPlace(int utf8Index) {
        if (!(entry(utf8Index) instanceof Utf8Info)) {
            return false;
        }
        Map<SiteKind, Integer> roles = this.roles.get(utf8Index);
        if (roles == null || roles.isEmpty()) {
            return false;
        }
        for (SiteKind kind : roles.keySet()) {
            if (!kind.isTypeRole() && kind != SiteKind.MEMBER_NAME) {
                return false;
            }
        }
        return !sites.hasOpaqueAttributes();
    }

    /** Why an entry may not be changed in place. */
    private String refused(int utf8Index) {
        for (RenameProblem problem : sites.problems()) {
            if (problem.code().equals(RenameProblem.OPAQUE_ATTRIBUTE)) {
                return "#" + utf8Index + " of " + location(sites) + " can not be changed in place: " + problem.message()
                        + ". The entry is copied, and the type sites are pointed at the copy";
            }
        }
        Map<SiteKind, Integer> roles = this.roles.get(utf8Index);
        if (roles == null || roles.isEmpty()) {
            return "#" + utf8Index + " of " + location(sites) + " is read by nothing in the file: there is no type site"
                    + " to point at another text";
        }
        return "#" + utf8Index + " of " + location(sites) + " is read as " + roles.keySet() + ", and not only as a type"
                + " or as the name of a member: a change in place would change what the other readers see. The entry"
                + " is copied, and the type sites are pointed at the copy";
    }

    // ---- the kinds and the tags ----

    /** Whether the entry is what the kind of a site says the entry at its index must be. */
    private static boolean accepts(SiteKind kind, ConstantPoolItem entry) {
        int tag = entry.getTag();
        if (kind.isUtf8Role()) {
            return tag == UTF8;
        }
        return switch (kind) {
            case CLASS_INDEX -> tag == CLASS;
            case NAT_INDEX -> tag == NAME_AND_TYPE;
            case MEMBER_REF_INDEX -> tag == 9 || tag == 10 || tag == 11;
            case METHOD_HANDLE_INDEX -> tag == 15;
            // a loadable constant, a method handle, a method type, or a dynamic constant or call site
            case CONSTANT_INDEX -> tag == 3 || tag == 4 || tag == 5 || tag == 6 || tag == CLASS || tag == STRING
                    || tag == 15 || tag == 16 || tag == 17 || tag == 18;
            case MODULE_INDEX -> tag == 19;
            case PACKAGE_INDEX -> tag == 20;
            default -> false;
        };
    }

    /** What the kind of a site says the entry at its index is. */
    private static String article(SiteKind kind) {
        return switch (kind) {
            case CLASS_INDEX -> "a CONSTANT_Class_info entry";
            case NAT_INDEX -> "a CONSTANT_NameAndType_info entry";
            case MEMBER_REF_INDEX -> "a CONSTANT_Fieldref_info, a CONSTANT_Methodref_info or a CONSTANT_InterfaceMethodref_info entry";
            case METHOD_HANDLE_INDEX -> "a CONSTANT_MethodHandle_info entry";
            case CONSTANT_INDEX -> "a constant, a method handle, a method type or a dynamic constant or call site";
            case MODULE_INDEX -> "a CONSTANT_Module_info entry";
            case PACKAGE_INDEX -> "a CONSTANT_Package_info entry";
            default -> "a CONSTANT_Utf8_info entry";
        };
    }

    // ---- the pool ----

    /** The entry of the pool at an index, or {@code null} when the index is 0, past the end, or a placeholder. */
    private ConstantPoolItem entry(int index) {
        return index >= 1 && index <= pool.size() ? pool.get(index - 1) : null;
    }

    /** The decoded text of the {@code Utf8} entry at an index, or {@code null} when the index leads to none. */
    private String text(short index) {
        return entry(index & 0xFFFF) instanceof Utf8Info utf8 ? utf8.getBytesStr() : null;
    }

    /** Whether the {@code Utf8} entry at an index has exactly these bytes. */
    private boolean isText(short index, byte[] bytes) {
        return entry(index & 0xFFFF) instanceof Utf8Info utf8 && Arrays.equals(utf8.getBytes(), bytes);
    }

    /** {@code #<i>n</i> of <i>file</i>} and what stands there, when it is not what an operation needs there. */
    private String notAnEntry(int index, String needed) {
        StringBuilder message = new StringBuilder("#" + index + " of " + location(sites));
        ConstantPoolItem entry = entry(index);
        if (entry == null) {
            message.append(" is no entry of the pool (").append(index == 0 ? "the index 0 is kept for no entry"
                    : index > pool.size() ? "the pool holds " + pool.size() + " entries"
                    : "the position after a long or a double constant is no entry").append(')');
        } else {
            message.append(" is a ").append(NAMES.getOrDefault(entry.getTag(), "constant of tag " + entry.getTag()));
        }
        return message.append(": ").append(needed).append(" is needed").toString();
    }

    private static String location(FileSites sites) {
        return sites.entry().binaryName() + "@" + (sites.entry().version() == 0 ? "base" : sites.entry().version());
    }
}
