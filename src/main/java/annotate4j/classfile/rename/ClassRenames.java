package annotate4j.classfile.rename;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * The final names of the classes a set of requests renames (section 4.6 of the plan):
 * the old binary name of every class with the name it gets, in the order of the nodes of
 * the space. The map is built from the requests alone — every name resolved against the
 * state of the space the requests were made against — and is the one map every part of
 * the plan works with: the texts, the sites, the paths and the expected state of the
 * references.
 *
 * @author Eugene Savin
 */
final class ClassRenames {

    private final Map<String, String> names;
    private final Map<String, String> before;

    private ClassRenames(Map<String, String> names) {
        this.names = Collections.unmodifiableMap(new LinkedHashMap<String, String>(names));
        Map<String, String> before = new HashMap<String, String>();
        for (Map.Entry<String, String> entry : this.names.entrySet()) {
            before.put(entry.getValue(), entry.getKey());
        }
        this.before = Collections.unmodifiableMap(before);
    }

    /** No class renamed. */
    static ClassRenames none() {
        return new ClassRenames(Map.of());
    }

    /**
     * The final names of the classes of the space in the given order, by their old names.
     *
     * @param ordered the old names with the new ones, in the order of the nodes
     * @return the names
     */
    static ClassRenames of(Map<String, String> ordered) {
        return new ClassRenames(ordered);
    }

    /**
     * Whether anything is renamed.
     *
     * @return {@code true} when at least one class gets another name
     */
    boolean isEmpty() {
        return names.isEmpty();
    }

    /**
     * The old names of the renamed classes, in the order of the nodes of the space.
     *
     * @return the names
     */
    Set<String> olds() {
        return names.keySet();
    }

    /**
     * Whether the class of that old name is renamed.
     *
     * @param oldName a binary name
     * @return {@code true} when the class gets another name
     */
    boolean renames(String oldName) {
        return names.containsKey(oldName);
    }

    /**
     * The new name of a class.
     *
     * @param oldName the old binary name of a renamed class
     * @return the new binary name
     */
    String of(String oldName) {
        return names.get(oldName);
    }

    /**
     * The binary name a class has after the renaming: the new one for a renamed class,
     * the one given for every other.
     *
     * @param oldName a binary name
     * @return the name after the renaming
     */
    String after(String oldName) {
        String renamed = names.get(oldName);
        return renamed == null ? oldName : renamed;
    }

    /**
     * The binary name a class had before the renaming: the old one for a renamed class,
     * the one given for every other name.
     *
     * @param newName a binary name as the renaming spells it
     * @return the name before the renaming
     */
    String before(String newName) {
        String old = before.get(newName);
        return old == null ? newName : old;
    }

    /**
     * The map as a function: every class to the name it gets, every other name to itself.
     *
     * @return the function
     */
    UnaryOperator<String> function() {
        return this::after;
    }

    @Override
    public String toString() {
        return names.toString();
    }
}
