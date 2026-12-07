package annotate4j.classfile.link;

import java.util.Optional;

/**
 * Where the reference linker reads the classes and interfaces the class space does not
 * hold (plan task 3.3): the external declarations a reference can resolve to, and the
 * external superclasses and superinterfaces of the classes of the space. The default
 * provider reads the platform classes of the running virtual machine
 * ({@link #platform()}); the tests use a deterministic provider that answers exactly what
 * it was given. A class the provider does not know — one that is not there, or one whose
 * reflection graph can not be read — is {@link Optional#empty()}, and the renaming treats
 * it as an unknown external class (decision D2 of the plan).
 *
 * @author Eugene Savin
 */
public interface ExternalDeclarationProvider {

    /**
     * A provider that knows nothing: every class outside the space is unknown.
     *
     * @return the provider
     */
    static ExternalDeclarationProvider none() {
        return name -> Optional.<ExternalClass>empty();
    }

    /**
     * The provider of the platform classes of the running virtual machine, read through
     * the platform class loader without initializing a class. The system class path is not
     * consulted: on it lie the jars a test reads as data, and their classes must not
     * answer for the platform.
     *
     * @return the provider
     */
    static ExternalDeclarationProvider platform() {
        return new PlatformExternalDeclarationProvider();
    }

    /**
     * The class or interface with that binary name.
     *
     * @param binaryName the binary name ({@code java/util/List}), or the descriptor of an array type ({@code [I})
     * @return the class, or empty when the provider does not know it
     */
    Optional<ExternalClass> externalClass(String binaryName);
}
