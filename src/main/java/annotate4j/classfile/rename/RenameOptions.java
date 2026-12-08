package annotate4j.classfile.rename;

/**
 * The options of the renaming mechanism (section 4.6 of the plan). An options object is
 * immutable: a method with the name of an option gives a copy with that option set.
 * <pre>
 * RenameOptions options = RenameOptions.defaults().adaptClassStrings(true);
 * </pre>
 *
 * @author Eugene Savin
 */
public final class RenameOptions {

    private RenameOptions() {
    }

    /**
     * The options by default: string constants that spell an old name of a class are
     * left as they are, and a class outside the space that the provider does not know is
     * a warning.
     *
     * @return the default options
     */
    public static RenameOptions defaults() {
        throw new UnsupportedOperationException("RenameOptions comes with plan task 5.1");
    }
}
