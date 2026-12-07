package annotate4j.classfile.link;

import java.util.Map;
import java.util.Set;

/**
 * The classification of the index fields of the model (plan task 3.1): a row
 * {@code <declaring class>#<field>} → {@link SiteKind} for every ordered field of the
 * type {@code short}, {@code short[]} or {@code List<Short>} that is reachable from
 * {@code ClassFile}, and the fields the specification allows to be zero. The table is
 * checked against the type graph of the model — the {@code TypeGraphWalker} of core over
 * {@code ClassFile} — when the linker is created: a field of one of these types without a
 * row is an {@link IllegalStateException} that names the class and the field, so a
 * structure the model gains later without a row can not go unnoticed.
 *
 * @author Eugene Savin
 */
public final class SiteTable {

    private SiteTable() {
    }

    /**
     * The kind of an index field.
     *
     * @param row the field as {@code <declaring class>#<field>}
     * @return the kind, or {@code null} when the field has no row
     */
    public static SiteKind kind(String row) {
        throw new UnsupportedOperationException("SiteTable comes with plan task 3.1");
    }

    /**
     * Whether the specification allows the index to be zero: zero means "there is none".
     *
     * @param row the field as {@code <declaring class>#<field>}
     * @return {@code true} when the field may be zero
     */
    public static boolean zeroAllowed(String row) {
        throw new UnsupportedOperationException("SiteTable comes with plan task 3.1");
    }

    /**
     * The table: every row with its kind.
     *
     * @return the rows by {@code <declaring class>#<field>}, an immutable map in a fixed order
     */
    public static Map<String, SiteKind> rows() {
        throw new UnsupportedOperationException("SiteTable comes with plan task 3.1");
    }

    /**
     * The scope of the self-check: every ordered field of the type {@code short},
     * {@code short[]} or {@code List<Short>} reachable from {@code ClassFile} through the
     * type graph of the model.
     *
     * @return the fields as {@code <declaring class>#<field>}, an immutable set
     */
    public static Set<String> scope() {
        throw new UnsupportedOperationException("SiteTable comes with plan task 3.1");
    }

    /**
     * The self-check: every field of the scope has exactly one row.
     *
     * @throws IllegalStateException when a field of the scope has no row; the message names
     *                               the class and the field
     */
    public static void check() {
        throw new UnsupportedOperationException("SiteTable comes with plan task 3.1");
    }

    /**
     * The self-check over the table without some of its rows — for the tests: removing a
     * row must be refused.
     *
     * @param without rows to leave out
     * @throws IllegalStateException naming the class and the field of a row that was left out
     */
    public static void checkWithout(String... without) {
        throw new UnsupportedOperationException("SiteTable comes with plan task 3.1");
    }
}
