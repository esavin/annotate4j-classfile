package annotate4j.classfile.link;

/**
 * What the rule of section 5.4.5 of the JVM specification needs to know about the classes
 * it is applied to: the superclass of a class, its run-time package, and the flags of a
 * method it declares. The {@link Resolver} answers over the classes of one runtime view;
 * the renaming mechanism answers over the same classes under the names a renaming would
 * give them, so that the override relations before and after a renaming are compared by
 * one and the same rule.
 *
 * @author Eugene Savin
 */
public interface OverrideContext {

    /**
     * The direct superclass of a class.
     *
     * @param className the binary name of a class
     * @return the binary name of its superclass, or {@code null} when it has none or is not known
     */
    String superclass(String className);

    /**
     * The run-time package of a class: its package, the classes of one loader being assumed.
     *
     * @param className the binary name of a class
     * @return the package, the empty string for the default package
     */
    String runtimePackage(String className);

    /**
     * The access flags of a method a class declares.
     *
     * @param className   the binary name of a class or an interface
     * @param name        the name of the method
     * @param descriptor  the descriptor of the method
     * @return the flags, or a negative number when the class declares no such method or is not known
     */
    int declared(String className, String name, String descriptor);
}
