package annotate4j.classfile.validation;

/**
 * One finding of the class file validator: what a rule found, and where. A rule of the
 * validator is a condition of the JVM specification, chapter 4, that depends on the
 * version of the file or on the shape of a structure; the id is the one the plan of the
 * project gives it, {@code "V-03"} for a constant whose tag is not defined in the version
 * of the file.
 *
 * @param ruleId   the id of the rule that found the violation
 * @param severity the level of the rule: an error is a file a virtual machine that follows
 *                 the specification rejects, a warning is a file the specification allows
 *                 but the project does not guarantee, or a construct the specification no
 *                 longer interprets
 * @param message  what is wrong, in the terms of the specification
 * @param location the address of the item in the file: {@code "class"},
 *                 {@code "constant_pool #17"}, {@code "field #2 «name»"},
 *                 {@code "method #3 «foo» (I)"}, {@code "method #3 «foo» (I) / attribute «Code»"},
 *                 {@code "attribute «InnerClasses» / classes[2]"}
 * @author Eugene Savin
 */
public record Violation(String ruleId, Severity severity, String message, String location) {

    /** The level of a rule: what a violation means for the file. */
    public enum Severity {
        /** The file does not follow the specification: a virtual machine that follows it rejects the file. */
        ERROR,
        /**
         * The file is not what the specification defines for its version, but nothing
         * rejects it: a version the project does not guarantee, or a flag the
         * specification no longer interprets.
         */
        WARNING
    }
}
