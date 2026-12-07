package annotate4j.classfile.link;

import java.util.List;

/**
 * What a file of the class space says about the class or the interface it declares: its
 * flags, its superclass and its interfaces, its nest and the classes it permits (plan task
 * 3.4). Read from the file itself, so the files of one multi-release class may differ.
 *
 * @param name                the binary name of the class, or the name of the module
 * @param accessFlags         the {@code access_flags} of the class file
 * @param module              whether the file is a module descriptor
 * @param interfaceType       whether the class is an interface or an annotation type
 * @param superclass          the binary name of the superclass, or {@code null} for
 *                            {@code java.lang.Object}, for an interface and for a module
 *                            descriptor
 * @param interfaces          the binary names of the direct interfaces
 * @param nestHost            the binary name of the host of the nest the class says it
 *                            belongs to, or {@code null} when it says none
 * @param nestMembers         the binary names the class lists as the members of its nest
 * @param permittedSubclasses the binary names the class lists as its direct subclasses or subinterfaces
 * @author Eugene Savin
 */
public record Supertypes(String name, int accessFlags, boolean module, boolean interfaceType, String superclass,
                         List<String> interfaces, String nestHost, List<String> nestMembers,
                         List<String> permittedSubclasses) {

    /**
     * Whether the class has the given flag or flags set.
     *
     * @param flag the flag or flags
     * @return {@code true} when every bit is set
     */
    public boolean has(int flag) {
        return AccessFlags.has(accessFlags, flag);
    }
}
