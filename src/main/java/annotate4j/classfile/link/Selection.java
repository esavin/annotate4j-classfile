package annotate4j.classfile.link;

import java.util.List;
import java.util.Map;

/**
 * What a virtual invocation selects in one runtime view (plan task 3.4; the JVM
 * specification, section 5.4.6): for every class of the space that is a subtype of the
 * class the reference names and that the view has a file for, the method the invocation
 * would run on an instance of that class.
 * <p>
 * A class has <b>one</b> selected method when the lookup finds exactly one; <b>none</b>
 * when the class declares nothing that can override the resolved method and no default
 * method applies — at run time the invocation throws an {@code AbstractMethodError};
<b>several</b> when two unrelated default methods are maximally specific — at run time
 * the invocation throws an {@code IncompatibleClassChangeError}. The linker reports both
 * cases as they are and never picks one of several: a renaming must refuse them.
 *
 * @param view             the view whose hierarchy was used
 * @param site             the operand of the instruction
 * @param resolution       the resolution of the reference of the instruction in the view
 * @param selected         the method each run-time class selects, by binary name of the class: one, none or several
 * @param externalPossible whether a class outside the space may be the run-time class: the class the reference names
 *                         is an interface, or a class that is not final
 * @author Eugene Savin
 */
public record Selection(RuntimeView view, ReferenceSite site, Resolution resolution, Map<String, List<MemberKey>> selected,
                        boolean externalPossible) {

    /**
     * The method a run-time class selects.
     *
     * @param runtimeClass the binary name of a class of the space
     * @return the method: one for a selection, none for an abstract method that is not implemented, several for an ambiguity
     */
    public List<MemberKey> selected(String runtimeClass) {
        List<MemberKey> methods = selected.get(runtimeClass);
        return methods == null ? List.<MemberKey>of() : methods;
    }

    /**
     * Whether some run-time class selects no method, or more than one.
     *
     * @return {@code true} when the invocation can not run on every class of the space
     */
    public boolean isIndefinite() {
        for (List<MemberKey> methods : selected.values()) {
            if (methods.size() != 1) {
                return true;
            }
        }
        return false;
    }
}
