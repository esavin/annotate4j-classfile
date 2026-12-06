package annotate4j.classfile.validation;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.validation.rule.AccStrictFlagRule;
import annotate4j.classfile.validation.rule.AttributeLengthRule;
import annotate4j.classfile.validation.rule.AttributeLocationRule;
import annotate4j.classfile.validation.rule.ClassInitializerRule;
import annotate4j.classfile.validation.rule.CodeAttributeRule;
import annotate4j.classfile.validation.rule.ConstantPoolTagRule;
import annotate4j.classfile.validation.rule.InnerClassesOuterClassRule;
import annotate4j.classfile.validation.rule.InvokeDynamicRule;
import annotate4j.classfile.validation.rule.InterfaceMethodFlagsRule;
import annotate4j.classfile.validation.rule.InterfaceMethodInvocationRule;
import annotate4j.classfile.validation.rule.JavaBaseRequiresRule;
import annotate4j.classfile.validation.rule.LoadableConstantRule;
import annotate4j.classfile.validation.rule.MajorVersionRangeRule;
import annotate4j.classfile.validation.rule.MethodHandleReferenceRule;
import annotate4j.classfile.validation.rule.MinorVersionRule;
import annotate4j.classfile.validation.rule.ModuleConstantRule;
import annotate4j.classfile.validation.rule.NestAndSealedClassRule;
import annotate4j.classfile.validation.rule.PoolIndexRule;
import annotate4j.classfile.validation.rule.PredefinedAttributeRule;
import annotate4j.classfile.validation.rule.ReservedOpcodeRule;
import annotate4j.classfile.validation.rule.SubroutineInstructionRule;
import annotate4j.classfile.validation.rule.UnassignedAccessFlagRule;

import java.util.List;
import java.util.Objects;

/**
 * The class file validator of the project: a set of independent {@link ValidationRule}
 * objects and one walk of the loaded tree ({@code ClassFileWalker}), which calls the
 * hook of every rule for every item the rule is about. A rule is added by writing its
 * class and giving it to a constructor — or to the list of the default constructor, which
 * holds every rule of the library — without touching the walk or any other rule.
 * <p>
 * The validator holds no state: it can be shared and used from several threads. A
 * malformed model never makes it throw. An item a rule can not resolve is skipped by the
 * rule; a rule that fails is reported under {@link #INTERNAL_FAILURE_RULE_ID}, with the
 * id of the rule and the address of the item in the message, and the walk goes on; if the
 * walk itself fails, what it found stands and the failure is reported the same way at the
 * address {@code "class"}.
 *
 * @author Eugene Savin
 */
public class RuleBasedClassFileValidator implements ClassFileValidator {

    /**
     * The rule id of the report that a rule could not check an item, or that the walk of
     * the file failed: the file was not checked by that rule. It is an id of the validator,
     * not of the specification — it points at a bug in a rule or at a model too malformed
     * to be walked.
     */
    public static final String INTERNAL_FAILURE_RULE_ID = "V-INT";

    private final List<ValidationRule> rules;

    /**
     * A validator with every rule of the library.
     */
    public RuleBasedClassFileValidator() {
        this(defaultRules());
    }

    /** Every rule of the library: the rules of the versions, V-01 through V-16, then the structural rules, S-01 on. */
    private static List<ValidationRule> defaultRules() {
        return List.of(
                new MajorVersionRangeRule(),
                new MinorVersionRule(),
                new ConstantPoolTagRule(),
                new InnerClassesOuterClassRule(),
                new PredefinedAttributeRule(),
                new AccStrictFlagRule(),
                new ClassInitializerRule(),
                new InvokeDynamicRule(),
                new InterfaceMethodFlagsRule(),
                new InterfaceMethodInvocationRule(),
                new JavaBaseRequiresRule(),
                new LoadableConstantRule(),
                new MethodHandleReferenceRule(),
                new ModuleConstantRule(),
                new SubroutineInstructionRule(),
                new UnassignedAccessFlagRule(),
                new AttributeLocationRule(),
                new AttributeLengthRule(),
                new CodeAttributeRule(),
                new NestAndSealedClassRule(),
                new PoolIndexRule(),
                new ReservedOpcodeRule());
    }

    /**
     * A validator with the given rules, in this order.
     *
     * @param rules the rules; none may be {@code null}
     */
    public RuleBasedClassFileValidator(ValidationRule... rules) {
        this(List.of(rules));
    }

    /**
     * A validator with the given rules, in the order of the list.
     *
     * @param rules the rules; none may be {@code null}
     */
    public RuleBasedClassFileValidator(List<ValidationRule> rules) {
        this.rules = List.copyOf(rules);
    }

    @Override
    public List<Violation> validate(ClassFile classFile) {
        Objects.requireNonNull(classFile, "classFile");
        ValidationContext context = new ValidationContext(classFile);
        try {
            new ClassFileWalker(context, rules).walk();
        } catch (RuntimeException e) {
            context.reportWalkFailure(e);
        }
        return List.copyOf(context.violations());
    }

    /**
     * The rules of this validator, in the order their hooks are called.
     *
     * @return an immutable list
     */
    public List<ValidationRule> rules() {
        return rules;
    }
}
