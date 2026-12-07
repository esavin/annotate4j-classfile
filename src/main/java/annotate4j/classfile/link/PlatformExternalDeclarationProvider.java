package annotate4j.classfile.link;

import java.util.Optional;

/**
 * The provider of the external declarations by default (decision D20 of the plan): the
 * classes and interfaces of the platform of the running virtual machine, read with
 * reflection through {@code ClassLoader.getPlatformClassLoader()} — without initializing
 * a class — never through the system class path. An array type is known whatever its
 * component type is. A class the loader does not load, or one whose declared members can
 * not be read — a method whose signature names a type that is not there makes
 * {@code getDeclaredMethods} fail with a {@code NoClassDefFoundError} — is unknown, and
 * the provider throws nothing.
 *
 * @author Eugene Savin
 */
public final class PlatformExternalDeclarationProvider implements ExternalDeclarationProvider {

    /**
     * The provider of the platform classes of the running virtual machine.
     */
    public PlatformExternalDeclarationProvider() {
        throw new UnsupportedOperationException("PlatformExternalDeclarationProvider comes with plan task 3.3");
    }

    /**
     * The provider of the classes a class loader loads; for the tests, which need a loader
     * of their own to show what the provider does with a class it can not read.
     *
     * @param loader the class loader the classes are read through
     */
    public PlatformExternalDeclarationProvider(ClassLoader loader) {
        throw new UnsupportedOperationException("PlatformExternalDeclarationProvider comes with plan task 3.3");
    }

    @Override
    public Optional<ExternalClass> externalClass(String binaryName) {
        throw new UnsupportedOperationException("PlatformExternalDeclarationProvider comes with plan task 3.3");
    }
}
