package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.utils.ModifiedUtf8;
import annotate4j.core.bin.exceptions.FieldReadException;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The pool editor over the class files of three artifacts of the corpus (plan task 4.1,
 * item (v)): snakeyaml, jackson-core and guava — 1 297 physical class files with the
 * multi-release versions and the module descriptors among them. For every class entry the
 * name it spells is set, and for every {@code Utf8} entry that is read as a type and as
 * nothing else the text it decodes to: nothing changes, and the file is written as the
 * source. Every {@code Utf8} entry that is read in another role too — a member name a
 * string constant spells, a text, an attribute name — is refused for that change, and the
 * file is written as the source all the same. Then one descriptor is really changed in
 * place: the entry and every pair that holds its index are found again as an independent
 * walk of the pool finds them, the file is written differently, and {@code undo()} gives
 * the source back.
 * <p>
 * Every artifact is loaded into a space of its own rather than taken from the shared
 * cache of {@link LinkerSpaces}: this test changes a model in place while the other
 * corpus tests read those shared spaces concurrently, and an {@code undo()} under a
 * {@code finally} can not keep a concurrent reader from seeing the intermediate text.
 * The {@code finally} in {@code check} stays as local protection of the checks that
 * follow the undo. The method depends on the focused tests of the editor, the way
 * TestNG 7.9 honours it.
 *
 * @author Eugene Savin
 */
public class PoolEditorCorpusTest {

    /** The three artifacts the suite reads: a multi-release jar, a multi-release jar whose versions disagree, and the largest. */
    private static final List<String> ARTIFACTS = List.of("snakeyaml-2.3", "jackson-core-2.18.3", "guava-r07");

    /** What the three artifacts hold between them: base files, multi-release files and module descriptors. */
    private static final int FILES = 238 + 221 + 838;

    /** What the walk counted. */
    private static final class Counts {

        private final AtomicInteger files = new AtomicInteger();
        private final AtomicInteger classNames = new AtomicInteger();
        private final AtomicInteger typeTexts = new AtomicInteger();
        private final AtomicInteger otherTexts = new AtomicInteger();
        private final AtomicInteger realEdits = new AtomicInteger();
        private final AtomicInteger rekeyedPairs = new AtomicInteger();
        private final AtomicInteger filesWithoutAPair = new AtomicInteger();
    }

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testNoEntryOfTheArtifactsChangesWhenItIsSetToWhatItAlreadySaysAndARealChangeIsCoherentAndTakenBack()
            throws Exception {
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        Counts counts = new Counts();
        for (String artifact : ARTIFACTS) {
            ClassSpace space = load(artifact);
            Linker linker = space.linker();
            for (ClassFileEntry entry : linker.files()) {
                try {
                    check(entry, linker.file(entry), counts);
                } catch (RuntimeException | Error e) {
                    failures.add(artifact + " " + entry.location() + ": " + e);
                }
            }
        }
        Assert.assertTrue(failures.isEmpty(), "the pool editor over the class files of snakeyaml, jackson-core and guava:"
                + "\n" + String.join("\n", failures));
        Assert.assertEquals(counts.files.get(), FILES, "every physical class file of the three artifacts");
        Assert.assertTrue(counts.realEdits.get() > FILES - counts.filesWithoutAPair.get() - 10,
                "a descriptor was really changed in place in " + counts.realEdits.get() + " files, " + counts.filesWithoutAPair.get()
                        + " having no pair whose descriptor is a type alone");
        Assert.assertTrue(counts.rekeyedPairs.get() >= counts.realEdits.get(), "pairs were found again under their new descriptor: "
                + counts.rekeyedPairs.get());
        System.out.println("[corpus] the pool editor over " + counts.files.get() + " class files of three artifacts: "
                + counts.classNames.get() + " class entries and " + counts.typeTexts.get() + " type texts set to what they"
                + " already say, " + counts.otherTexts.get() + " texts refused for a change in place, " + counts.realEdits.get()
                + " descriptors really changed with " + counts.rekeyedPairs.get() + " pairs found under the new one,"
                + " every file written as its source before the change and after the undo");
    }

    /** Loads the artifact into a fresh space of its own, the way {@link LinkerSpaces} loads it, without caching. */
    private static ClassSpace load(String artifact) {
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            Path jar = Corpus.artifacts().get(artifact);
            if (jar == null) {
                throw new IllegalArgumentException("the corpus has no artifact " + artifact);
            }
            return ClassSpace.load(jar);
        } catch (IOException | FieldReadException e) {
            throw new IllegalStateException("the artifact " + artifact + " can not become a space", e);
        }
    }

    private static void check(ClassFileEntry entry, FileSites sites, Counts counts) throws Exception {
        ClassFile model = entry.classFile();
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        byte[] source = entry.originalBytes();
        counts.files.incrementAndGet();

        // every class entry and every type text is set to what it already says: a real no-op, file by file
        PoolEditor editor = new PoolEditor(model, sites);
        for (int index = 1; index <= pool.size(); index++) {
            ConstantPoolItem item = pool.get(index - 1);
            if (item instanceof ClassInfo classInfo) {
                String name = text(pool, classInfo.getNameIndex());
                if (name != null) {
                    editor.setClassName(index, name);
                }
                counts.classNames.incrementAndGet();
            } else if (item instanceof Utf8Info utf8 && sites.editableInPlace(index)) {
                editor.setText(index, utf8.getBytesStr());
                counts.typeTexts.incrementAndGet();
            }
        }
        if (editor.isChanged()) {
            throw new AssertionError("the editor says it changed the file although every text was set to what it already says");
        }
        if (!Arrays.equals(dump(model), source)) {
            throw new AssertionError("written differently from the source after every text was set to what it already says");
        }

        // every other text is refused for a change in place, by an editor of its own: a refusal takes the edits back
        PoolEditor refusing = new PoolEditor(model, sites);
        for (int index = 1; index <= pool.size(); index++) {
            if (pool.get(index - 1) instanceof Utf8Info utf8 && !sites.editableInPlace(index)) {
                try {
                    refusing.setText(index, utf8.getBytesStr());
                    throw new AssertionError("#" + index + " «" + utf8.getBytesStr() + "» is read as " + sites.roles(index)
                            + " and was changed in place all the same");
                } catch (IllegalStateException e) {
                    counts.otherTexts.incrementAndGet();
                }
            }
        }
        if (refusing.isChanged()) {
            throw new AssertionError("the editor says a refused change changed the file");
        }

        // a real change: the descriptor of the first pair whose descriptor is a type alone
        int described = -1;
        int pairsHoldingIt = 0;
        for (int index = 1; index <= pool.size() && described < 0; index++) {
            if (pool.get(index - 1) instanceof NameAndTypeInfo pair) {
                int descriptor = pair.getDescriptorIndex() & 0xFFFF;
                if (sites.editableInPlace(descriptor)) {
                    described = descriptor;
                }
            }
        }
        if (described < 0) {
            counts.filesWithoutAPair.incrementAndGet();
            return;
        }
        for (ConstantPoolItem item : pool) {
            if (item instanceof NameAndTypeInfo pair && (pair.getDescriptorIndex() & 0xFFFF) == described) {
                pairsHoldingIt++;
            }
        }
        String before = text(pool, (short) described);
        String after = before + " ";
        try {
            editor.setText(described, after);
            Utf8Info changed = (Utf8Info) pool.get(described - 1);
            byte[] bytes = ModifiedUtf8.encode(after);
            if (!after.equals(changed.getBytesStr()) || changed.getLength() != bytes.length
                    || !Arrays.equals(changed.getBytes(), bytes)) {
                throw new AssertionError("the descriptor #" + described + " is «" + changed.getBytesStr() + "» with "
                        + changed.getBytes().length + " bytes and length " + changed.getLength() + " after the change to «"
                        + after + "»");
            }
            // the indexes of the editor are those of the pool as it is now: checked entry by entry and pair by pair
            // against a walk of the pool that knows nothing of the indexes
            for (int index = 1; index <= pool.size(); index++) {
                ConstantPoolItem item = pool.get(index - 1);
                if (item instanceof Utf8Info utf8) {
                    byte[] canonical = ModifiedUtf8.encode(utf8.getBytesStr());
                    if (Arrays.equals(utf8.getBytes(), canonical)) {
                        int expected = firstText(pool, canonical);
                        int found = editor.utf8(utf8.getBytesStr());
                        if (found != expected) {
                            throw new AssertionError("the text «" + utf8.getBytesStr() + "» is found at #" + found
                                    + " and the pool holds it at #" + expected + " first, after the change of #" + described);
                        }
                    }
                } else if (item instanceof NameAndTypeInfo pair) {
                    String name = text(pool, pair.getNameIndex());
                    String descriptor = text(pool, pair.getDescriptorIndex());
                    if (canonical(pool, pair.getNameIndex(), name) && canonical(pool, pair.getDescriptorIndex(), descriptor)) {
                        int expected = firstPair(pool, name, descriptor);
                        int found = editor.nameAndType(name, descriptor);
                        if (found != expected) {
                            throw new AssertionError("the pair " + name + ":" + descriptor + " is found at #" + found
                                    + " and the pool holds it at #" + expected + " first, after the change of #"
                                    + described);
                        }
                    }
                }
            }
            if (editor.utf8(before) == described) {
                throw new AssertionError("the descriptor #" + described + " is still found under the text «" + before
                        + "» it had");
            }
            if (!editor.canChangeInPlace(described)) {
                throw new AssertionError("the descriptor #" + described + " may not be changed in place after it was changed");
            }
            if (Arrays.equals(dump(model), source)) {
                throw new AssertionError("the change of the descriptor #" + described + " did not change the file");
            }
            counts.realEdits.incrementAndGet();
            counts.rekeyedPairs.addAndGet(pairsHoldingIt);
        } finally {
            // the space is this test's own; the undo stays as local protection for the checks below
            editor.undo();
        }

        // the way back: the file is the source again, and the roles are those of the linker again
        if (editor.isChanged()) {
            throw new AssertionError("the editor says it changed the file after undo");
        }
        if (!Arrays.equals(dump(model), source)) {
            throw new AssertionError("written differently from the source after undo");
        }
        for (int index = 1; index <= pool.size(); index++) {
            if (pool.get(index - 1) instanceof Utf8Info && editor.canChangeInPlace(index) != sites.editableInPlace(index)) {
                throw new AssertionError("the entry #" + index + " may " + (editor.canChangeInPlace(index) ? "" : "not ")
                        + "be changed in place after undo, and the linker says it may "
                        + (sites.editableInPlace(index) ? "" : "not ") + "be");
            }
        }
    }

    private static String text(List<ConstantPoolItem> pool, short index) {
        int position = index & 0xFFFF;
        return position >= 1 && position <= pool.size() && pool.get(position - 1) instanceof Utf8Info utf8
                ? utf8.getBytesStr() : null;
    }

    /** Whether the entry at the index holds the canonical encoding of a text: a malformed entry is left out of the check. */
    private static boolean canonical(List<ConstantPoolItem> pool, short index, String text) {
        return text != null && bytes(pool, index, ModifiedUtf8.encode(text));
    }

    /** Whether the entry at the index is a {@code Utf8} entry with exactly these bytes. */
    private static boolean bytes(List<ConstantPoolItem> pool, short index, byte[] expected) {
        int position = index & 0xFFFF;
        return position >= 1 && position <= pool.size() && pool.get(position - 1) instanceof Utf8Info utf8
                && Arrays.equals(utf8.getBytes(), expected);
    }

    /** The first entry of the pool whose bytes are these — a walk of the pool. */
    private static int firstText(List<ConstantPoolItem> pool, byte[] bytes) {
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof Utf8Info utf8 && Arrays.equals(utf8.getBytes(), bytes)) {
                return i + 1;
            }
        }
        return 0;
    }

    /** The first pair of the pool whose two texts have these bytes — a walk of the pool. */
    private static int firstPair(List<ConstantPoolItem> pool, String name, String descriptor) {
        byte[] nameBytes = ModifiedUtf8.encode(name);
        byte[] descriptorBytes = ModifiedUtf8.encode(descriptor);
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof NameAndTypeInfo pair && bytes(pool, pair.getNameIndex(), nameBytes)
                    && bytes(pool, pair.getDescriptorIndex(), descriptorBytes)) {
                return i + 1;
            }
        }
        return 0;
    }

    private static byte[] dump(ClassFile model) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new EntrySizeDumpBuilder(out).dump(model);
        return out.toByteArray();
    }
}
