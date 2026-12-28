# Validator Framework Function

## Description

The entry point of the module: a caller hands a loaded `ClassFile` model to a `ClassFileValidator`
and gets back the list of `Violation` objects the rules found, in the order of the walk. The work
is done by `RuleBasedClassFileValidator`, which holds an ordered list of `ValidationRule` objects
and runs one walk (`ClassFileWalker`) over the model, calling each rule's matching hook for each
item of the file. The validator works on the model as it was read — the version comes from the
root of the tree, nothing is injected — and a file of any version is validated the same way.
Bytecode verification (chapter 4, sections 4.9 and 4.10 of the JVM specification) is not part of
it.

## Key Features

- `ClassFileValidator.validate(ClassFile classFile)` returns `List<Violation>`; empty when the file
  has none, never `null`; a `null` argument throws `NullPointerException`.
- `RuleBasedClassFileValidator()` uses every rule of the library; the other two constructors take a
  custom set: `RuleBasedClassFileValidator(ValidationRule... rules)` and
  `RuleBasedClassFileValidator(List<ValidationRule> rules)`. No rule may be `null`.
- `rules()` returns the rules of the validator as an immutable list, in the order their hooks are
  called.
- The validator holds no state: it can be shared and used from several threads.
- The default rule set, in hook order, is: `MajorVersionRangeRule` (`V-01`), `MinorVersionRule`
  (`V-02`), `ConstantPoolTagRule` (`V-03`), `InnerClassesOuterClassRule` (`V-15`),
  `PredefinedAttributeRule` (`V-04`), `AccStrictFlagRule` (`V-09`), `ClassInitializerRule`
  (`V-07`), `InvokeDynamicRule` (`V-05`), `InterfaceMethodFlagsRule` (`V-08`),
  `InterfaceMethodInvocationRule` (`V-12`), `JavaBaseRequiresRule` (`V-13`),
  `LoadableConstantRule` (`V-10`), `MethodHandleReferenceRule` (`V-11`), `ModuleConstantRule`
  (`V-14`), `SubroutineInstructionRule` (`V-06`), `UnassignedAccessFlagRule` (`V-16`),
  `AttributeLocationRule` (`S-01`), `AttributeLengthRule` (`S-02`), `CodeAttributeRule` (`S-03`),
  `NestAndSealedClassRule` (`S-04`), `PoolIndexRule` (`S-06`), `ReservedOpcodeRule` (`S-05`).
- A malformed model never makes the validator throw. An item a rule cannot resolve is skipped; a
  rule that throws is reported under `RuleBasedClassFileValidator.INTERNAL_FAILURE_RULE_ID`
  (`"V-INT"`) with the id of the failing rule and the address of the item in the message, and the
  walk goes on; if the walk itself fails, what it found stands and the failure is reported the same
  way at the address `"class"`.
- `INTERNAL_FAILURE_RULE_ID` is an id of the validator, not of the specification: it points at a
  bug in a rule or at a model too malformed to be walked, never at a violation of the file.

## Implementation Notes

`RuleBasedClassFileValidator.validate` creates one `ValidationContext` per call and hands it,
together with the rule list, to `ClassFileWalker`, which is package-private and is the only place
that knows the traversal order:

```java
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
```

A new rule is a new class implementing `ValidationRule`; it is registered by giving it to a
constructor or by adding it to `defaultRules()`, and neither the walk nor any other rule changes.
`ClassFileWalker.dispatch` wraps every individual hook call in its own `try`/`catch`
(`RuntimeException`), which is what keeps a failing rule from costing the rest of the file its
answer. `defaultRules()` is private and static; the returned list is copied into an immutable
field.

## Related Documentation

### Technical Details
- [Rule Engine and Walk Design](../../design/classfile-validation/01-rule-engine-and-walk.md) - the rule/walk/context split and the failure policy
### Source Files
- src/main/java/annotate4j/classfile/validation/ClassFileValidator.java - the `validate` interface
- src/main/java/annotate4j/classfile/validation/RuleBasedClassFileValidator.java - the implementation, the default rule set and `INTERNAL_FAILURE_RULE_ID`
- src/main/java/annotate4j/classfile/validation/ClassFileWalker.java - the single walk of the model and the per-hook failure guard
### Related Functions
- [Violations and Validation Context](./02-violations-and-validation-context.md) - what the walk produces and what it hands to the rules
- [Custom Rules](./03-custom-rules.md) - the hooks the walk calls
- [Version Rules](./04-version-rules.md) - the `V-` rules of the default set
- [Structural Rules](./05-structural-rules.md) - the `S-` rules of the default set
