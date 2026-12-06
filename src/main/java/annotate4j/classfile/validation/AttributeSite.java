package annotate4j.classfile.validation;

/**
 * The attribute table an attribute appears in. The specification names five tables an
 * attribute can be defined for (the JVM specification, table 4.7-C), and an attribute
 * that is defined for one of them must not appear in another.
 *
 * @author Eugene Savin
 */
public enum AttributeSite {
    /** The {@code attributes} table of the {@code ClassFile} structure. */
    CLASS_FILE,
    /** The {@code attributes} table of a {@code field_info} structure. */
    FIELD,
    /** The {@code attributes} table of a {@code method_info} structure. */
    METHOD,
    /** The {@code attributes} table of a {@code Code} attribute. */
    CODE,
    /** The {@code attributes} table of a {@code record_component_info} structure. */
    RECORD_COMPONENT
}
