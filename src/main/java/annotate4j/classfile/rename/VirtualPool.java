package annotate4j.classfile.rename;

import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The constant pool of one class file as the plan leaves it, before anything is changed:
 * the final text of every {@code Utf8} entry — the text it has, or the one the plan
 * changes it to — and the entries the plan adds. The plan asks it for the entry a site
 * wanting a text is pointed at, and counts what the pool gains, so that a pool that can
 * not hold the additions is refused before the first byte changes. A text the pool does
 * not hold takes the next position the first time it is needed: the pool editor adds its
 * entries in the same order of first need, so the positions of the plan are the ones the
 * editor gives.
 *
 * @author Eugene Savin
 */
final class VirtualPool {

    private final List<ConstantPoolItem> pool;
    /** The entries by their final text, by ascending index. */
    private final Map<String, List<Integer>> byText = new HashMap<String, List<Integer>>();
    private int positions;
    private int additions;

    VirtualPool(List<ConstantPoolItem> pool) {
        this.pool = pool;
        positions = pool.size();
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof Utf8Info utf8 && utf8.getBytesStr() != null) {
                add(utf8.getBytesStr(), i + 1);
            }
        }
    }

    /**
     * The text of an entry is changed in place: from now on the entry is found under its
     * new text and under no other.
     *
     * @param index  the index of the entry, from 1
     * @param before the text the entry has
     * @param after  the text the entry gets
     */
    void retext(int index, String before, String after) {
        List<Integer> entries = byText.get(before);
        if (entries != null) {
            entries.remove(Integer.valueOf(index));
            if (entries.isEmpty()) {
                byText.remove(before);
            }
        }
        add(after, index);
    }

    /**
     * The entry a site wanting the text is pointed at: the first entry whose final text
     * is the text, or the next position of the pool when there is none — the entry the
     * pool editor would add.
     *
     * @param text the text the site is to hold
     * @return the index of the entry, from 1
     */
    int need(String text) {
        List<Integer> entries = byText.get(text);
        if (entries != null && !entries.isEmpty()) {
            return entries.get(0);
        }
        positions++;
        additions++;
        add(text, positions);
        return positions;
    }

    /**
     * How many entries the plan adds to the pool.
     *
     * @return the number of entries to add
     */
    int additions() {
        return additions;
    }

    /**
     * How many positions the pool holds after the plan: its size and the additions.
     *
     * @return the positions after the plan
     */
    int positions() {
        return positions;
    }

    /**
     * A copy of the {@code NameAndType} entry at the index is planned, with the final name
     * and the final descriptor: the texts the pool does not hold are added first, each as
     * {@link #need} adds it, and the copy takes the next position — in the order the pool
     * editor adds them.
     *
     * @param name       the final name of the copy
     * @param descriptor the final descriptor of the copy
     * @return the index of the copy
     */
    int needCopy(String name, String descriptor) {
        needBytes(name);
        needBytes(descriptor);
        positions++;
        additions++;
        return positions;
    }

    /** The text the pool holds by its bytes, or the next position it takes. */
    private int needBytes(String text) {
        List<Integer> entries = byText.get(text);
        if (entries != null && !entries.isEmpty()) {
            return entries.get(0);
        }
        positions++;
        additions++;
        add(text, positions);
        return positions;
    }

    private void add(String text, int index) {
        List<Integer> entries = byText.computeIfAbsent(text, key -> new ArrayList<Integer>());
        int at = entries.size();
        while (at > 0 && entries.get(at - 1) > index) {
            at--;
        }
        entries.add(at, index);
    }
}
