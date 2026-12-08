package annotate4j.classfile.rename;

/**
 * One renaming the mechanism made or would make: what was renamed, by its key before and
 * its key after. A class is named by its binary name; a member by
 * {@code owner#name:descriptor}; a physical declaration of a multi-release class adds
 * {@code @base} or {@code @{@code N}} to its owner; an adapted string constant is named
 * by its text. A request for a member names one member, and the report lists every
 * member the request renamed — the members of an override family the request did not
 * name among them.
 *
 * @param kind   {@link #CLASS}, {@link #METHOD}, {@link #FIELD}, {@link #RECORD_COMPONENT} or {@link #STRING}
 * @param oldKey the key before the renaming
 * @param newKey the key after the renaming
 * @author Eugene Savin
 */
public record RenameChange(String kind, String oldKey, String newKey) {

    /** A class, by its binary name. */
    public static final String CLASS = "CLASS";
    /** A method, by {@code owner#name:descriptor}. */
    public static final String METHOD = "METHOD";
    /** A field, by {@code owner#name:descriptor}. */
    public static final String FIELD = "FIELD";
    /** A record component, by {@code owner#name:descriptor}. */
    public static final String RECORD_COMPONENT = "RECORD_COMPONENT";
    /** A string constant that spelled the old name of a class and was adapted, by its text. */
    public static final String STRING = "STRING";
}
