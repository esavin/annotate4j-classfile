package annotate4j.classfile.link;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * A deterministic {@link ExternalDeclarationProvider} for the tests of the reference
 * linker: it answers exactly the classes it was given and knows no other, so that a test
 * of a resolution or of an access does not depend on the classes that happen to be on the
 * test class path or on the platform of the JDK that runs it.
 * <pre>
 * ExternalDeclarationProvider externals = FixedExternals.of(
 *         ExternalClass.builder("java/lang/Comparable").flags(AccessFlags.PUBLIC | AccessFlags.INTERFACE | AccessFlags.ABSTRACT)
 *                 .interfaceType().interfaces("java/lang/Object")
 *                 .method("compareTo", "(Ljava/lang/Object;)I", AccessFlags.PUBLIC | AccessFlags.ABSTSTRACT).build());
 * </pre>
 *
 * @author Eugene Savin
 */
public final class FixedExternals implements ExternalDeclarationProvider {

    private final Map<String, ExternalClass> classes = new LinkedHashMap<String, ExternalClass>();

    private FixedExternals(ExternalClass[] given) {
        for (ExternalClass type : given) {
            classes.put(type.name(), type);
        }
    }

    /**
     * A provider that knows exactly these classes and interfaces.
     *
     * @param given the classes
     * @return the provider
     */
    public static FixedExternals of(ExternalClass... given) {
        return new FixedExternals(given);
    }

    @Override
    public Optional<ExternalClass> externalClass(String binaryName) {
        return Optional.ofNullable(classes.get(binaryName));
    }
}
