package annotate4j.classfile.validation;

import annotate4j.classfile.structure.ClassFile;

import java.util.List;

/**
 * Checks a loaded class file against the rules of the JVM specification, chapter 4, that
 * depend on the version of the file or on the shape of its structures, and reports every
 * violation with its address in the file. The validator works on the model as it was read:
 * the version comes from the root of the tree, nothing is injected into the model, and a
 * file of any version is validated the same way. Bytecode verification (chapter 4,
 * sections 4.9 and 4.10) is not part of it.
 * <p>
 * {@link RuleBasedClassFileValidator} is the implementation of the project: a set of
 * {@link ValidationRule} objects and one walk of the tree.
 *
 * @author Eugene Savin
 */
public interface ClassFileValidator {

    /**
     * Validates a class file.
     *
     * @param classFile a model read by the loader of the project; a malformed model — an
     *                  index that leads nowhere, a missing list — is reported as a
     *                  violation or skipped, never thrown
     * @return the violations in the order of the walk; empty when the file has none,
     * never {@code null}
     * @throws NullPointerException when {@code classFile} is {@code null}
     */
    List<Violation> validate(ClassFile classFile);
}
