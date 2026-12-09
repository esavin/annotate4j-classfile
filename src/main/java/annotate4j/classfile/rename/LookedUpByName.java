package annotate4j.classfile.rename;

import annotate4j.classfile.link.ExternalClass;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.Supertypes;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Whether something outside the class files finds a class by its name (decision D21 of
 * the plan): a class that implements {@code java/io/Serializable} or
 * {@code java/io/Externalizable} — itself, through an ancestor in the space or through
 * one the provider of external declarations knows — is named in every stream serialized
 * before its renaming, and such a stream does not find the class after it. The ancestors
 * are walked through the files of the space and through the classes the provider knows
 * as one hierarchy; a class nobody knows ends a branch.
 *
 * @author Eugene Savin
 */
final class LookedUpByName {

    /** {@code java.io.Serializable}, in the spelling of the class file. */
    static final String SERIALIZABLE = "java/io/Serializable";
    /** {@code java.io.Externalizable}, in the spelling of the class file. */
    static final String EXTERNALIZABLE = "java/io/Externalizable";

    /**
     * What makes a class be found by its name, when something does.
     *
     * @param lookedUp the interface the class implements, {@link #SERIALIZABLE} or {@link #EXTERNALIZABLE}
     * @param declared the class or interface that declares it on the way: the class itself, or an ancestor
     * @author Eugene Savin
     */
    record Found(String lookedUp, String declared) {
    }

    private LookedUpByName() {
    }

    /**
     * Whether a class of the space implements {@code Serializable} or {@code Externalizable}: what the
     * checks of a member of the class ask of it, when the stream of the class names the member.
     *
     * @param linker    the linker of the space, for the declarations of its files and the provider of the rest
     * @param className the binary name of a class of the space
     * @return {@code true} when the class implements one of the two
     */
    static boolean serializable(Linker linker, String className) {
        Deque<String> queue = new ArrayDeque<String>();
        Set<String> met = new HashSet<String>();
        queue.add(className);
        while (!queue.isEmpty()) {
            String name = queue.poll();
            if (!met.add(name)) {
                continue;
            }
            for (String supertype : supertypesOf(linker, name)) {
                if (supertype.equals(SERIALIZABLE) || supertype.equals(EXTERNALIZABLE)) {
                    return true;
                }
                queue.add(supertype);
            }
        }
        return false;
    }

    /**
     * Whether a class of the space implements {@code Serializable} or {@code Externalizable}, or declares
     * a native method — whose function the loader binds by the binary name of its class.
     *
     * @param linker    the linker of the space, for the declarations of its files and the provider of the rest
     * @param className the binary name of a class of the space
     * @return the interface and the class that declares it on the way, or empty when the class implements neither
     */
    static Optional<Found> of(Linker linker, String className) {
        Deque<String> queue = new ArrayDeque<String>();
        Set<String> met = new HashSet<String>();
        queue.add(className);
        while (!queue.isEmpty()) {
            String name = queue.poll();
            if (!met.add(name)) {
                continue;
            }
            for (String supertype : supertypesOf(linker, name)) {
                if (supertype.equals(SERIALIZABLE) || supertype.equals(EXTERNALIZABLE)) {
                    return Optional.of(new Found(supertype, name));
                }
                queue.add(supertype);
            }
        }
        // the native methods: the loader binds the function of a native method by the binary name of its class,
        // and a class that changes its name loses the binding
        ClassNode node = linker.space().node(className);
        if (node != null && !node.isModule()) {
            for (ClassFileEntry file : node.files()) {
                if (hasNativeMethod(file)) {
                    return Optional.of(new Found("a native method", className));
                }
            }
        }
        return Optional.empty();
    }

    /** Whether the class file declares a method with {@code ACC_NATIVE}. */
    private static boolean hasNativeMethod(ClassFileEntry file) {
        if (file.classFile().getMethodList() == null) {
            return false;
        }
        for (annotate4j.classfile.structure.Method method : file.classFile().getMethodList()) {
            if (method != null && (method.getAccessFlags() & annotate4j.classfile.link.AccessFlags.NATIVE) != 0) {
                return true;
            }
        }
        return false;
    }

    /** The direct superclass and the direct interfaces of a class: of every file of it in the space, or of the class the provider knows. */
    private static List<String> supertypesOf(Linker linker, String name) {
        ClassNode node = linker.space().node(name);
        if (node != null && !node.isModule()) {
            List<String> names = new java.util.ArrayList<String>();
            for (ClassFileEntry file : node.files()) {
                Supertypes declared = linker.supertypes(file);
                if (declared.superclass() != null) {
                    names.add(declared.superclass());
                }
                names.addAll(declared.interfaces());
            }
            return names;
        }
        Optional<ExternalClass> external = linker.externals().externalClass(name);
        if (external.isEmpty()) {
            return List.of();
        }
        List<String> names = new java.util.ArrayList<String>(external.get().interfaces());
        if (external.get().superclass() != null) {
            names.add(external.get().superclass());
        }
        return names;
    }
}
