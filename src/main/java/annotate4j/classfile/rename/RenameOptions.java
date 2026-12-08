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

    private final boolean adaptClassStrings;
    private final boolean strictExternal;

    private RenameOptions(boolean adaptClassStrings, boolean strictExternal) {
        this.adaptClassStrings = adaptClassStrings;
        this.strictExternal = strictExternal;
    }

    /**
     * The options by default: a string constant that spells the old name of a renamed
     * class is left as it is and reported with {@code W-STRING-OLD-NAME}, and what the
     * space can not see outside it is a warning.
     *
     * @return the default options
     */
    public static RenameOptions defaults() {
        return new RenameOptions(false, false);
    }

    /**
     * Whether a string constant that spells the old name of a renamed class — in its
     * binary form {@code com/x/Foo} or in the form {@code Class.getName()} spells it,
     * {@code com.x.Foo} — is replaced by the new name in the same form, in every
     * {@code CONSTANT_String_info} entry the file holds. Off by default: the constant
     * is left as it is and reported with {@code W-STRING-OLD-NAME}. A string value of an
     * annotation is never adapted; the names an enumeration gives its constants and the
     * list of the names of the components of a record are never adapted either.
     *
     * @param adapt whether string constants are adapted
     * @return the options with the option set
     */
    public RenameOptions adaptClassStrings(boolean adapt) {
        return new RenameOptions(adapt, strictExternal);
    }

    /**
     * Whether a class outside the space that the provider of external declarations does
     * not know makes the renaming fail: what such a class declares — whether it is
     * accessible, whether a method of the space overrides one of its methods, whether it
     * belongs to a nest of the space — can not be told, and by default that is a warning
     * ({@code W-EXTERNAL-UNKNOWN}); with this option it is an error.
     *
     * @param strict whether the unknown outside is an error
     * @return the options with the option set
     */
    public RenameOptions strictExternal(boolean strict) {
        return new RenameOptions(adaptClassStrings, strict);
    }

    /**
     * Whether string constants that spell an old name of a class are adapted.
     *
     * @return {@code true} when they are replaced
     */
    public boolean adaptClassStrings() {
        return adaptClassStrings;
    }

    /**
     * Whether a class outside the space that the provider does not know is an error.
     *
     * @return {@code true} when it is
     */
    public boolean strictExternal() {
        return strictExternal;
    }

    @Override
    public String toString() {
        return "RenameOptions[adaptClassStrings=" + adaptClassStrings + ", strictExternal=" + strictExternal + "]";
    }
}
