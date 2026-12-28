# Validator Framework and Rule Tests Function

## Description
The validator is tested from two sides. `ValidationFrameworkTest` pins the framework: one
walk of the loaded tree that calls a hook of every rule for every item, a shared context
that answers what a rule needs to know, and a `Violation` record. `ValidatorOnCorrectFilesTest`
is the counterweight — the validator must report nothing on a correct class file of any
version. The package `annotate4j.classfile.validation.rule` then holds one test class per
rule, each building the malformed model that the rule is meant to catch.

## Key Features
- **Violation shape** (`ValidationFrameworkTest`) — `Violation` is a record with the
  components `ruleId`, `severity`, `message`, `location`, and `Violation.Severity` has the
  two constants `ERROR` and `WARNING`; `toString()` renders
  `Violation[ruleId=..., severity=..., message=..., location=...]`.
- **The walk** — the framework calls a hook of every rule for the class file, every
  constant, every field, every method, every attribute list (recursively, including the
  attributes of record components), the directives of a `Module` attribute, the classes of
  `InnerClasses`, the bootstrap methods and every instruction, handing each hook the address
  of its item. A malformed model — a bad index, a missing list — must never make the
  validator throw.
- **Correct files** (`ValidatorOnCorrectFilesTest`) — class files are compiled at run time
  for the releases the running JDK supports (`8`, `11`, `17`, `21`, `25`, plus `16` and
  `17` for records and sealed classes) from a sample that carries annotations, generics,
  lambdas, type annotations, records and a preview-free switch; the module declarations of
  the running JDK image are read as well. One violation of any rule fails the test.
- **One class per rule** — the rule tests of `annotate4j.classfile.validation.rule` assert
  the `ruleId()` of the reported violation: `AccStrictFlagRuleTest`, `AttributeLengthRuleTest`,
  `AttributeLocationRuleTest`, `ClassInitializerRuleTest`, `CodeAttributeRuleTest`,
  `ConstantPoolTagRuleTest`, `InnerClassesOuterClassRuleTest`, `InterfaceMethodFlagsRuleTest`,
  `InterfaceMethodInvocationRuleTest`, `InvokeDynamicRuleTest`, `JavaBaseRequiresRuleTest`,
  `LoadableConstantRuleTest`, `MajorVersionRangeRuleTest`, `MethodHandleReferenceRuleTest`,
  `MinorVersionRuleTest`, `ModuleConstantRuleTest`, `NestAndSealedClassRuleTest`,
  `PoolIndexRuleTest`, `PredefinedAttributeRuleTest`, `ReservedOpcodeRuleTest`,
  `SubroutineInstructionRuleTest` and `UnassignedAccessFlagRuleTest`.
- **Malformed models are built, not compiled** — the rule tests assemble the class file
  they need with `ClassFileFixtures.ClassFileBuilder` (and a `DataOutputStream` for byte
  level construction), so a violation is reachable without a compiler that could produce
  it.

## Related Documentation
### Technical Details
- [Test Suite Architecture Design](../../design/test-suite/01-test-suite-architecture.md) - how the rule tests are organized
### Source Files
- src/test/java/annotate4j/classfile/validation/ValidationFrameworkTest.java - the walk, the context and the violation shape
- src/test/java/annotate4j/classfile/validation/ValidatorOnCorrectFilesTest.java - nothing is reported on correct files
- src/test/java/annotate4j/classfile/validation/rule/PoolIndexRuleTest.java - pool index rule S-06
- src/test/java/annotate4j/classfile/validation/rule/AttributeLengthRuleTest.java - attribute length rule S-02
- src/test/java/annotate4j/classfile/validation/rule/AttributeLocationRuleTest.java - attribute location rule S-01
- src/test/java/annotate4j/classfile/validation/rule/ConstantPoolTagRuleTest.java - constant pool tag rule V-03
- src/test/java/annotate4j/classfile/validation/rule/PredefinedAttributeRuleTest.java - predefined attribute rule V-04
- src/test/java/annotate4j/classfile/validation/rule/ReservedOpcodeRuleTest.java - reserved opcode rule S-05
- src/test/java/annotate4j/classfile/validation/rule/SubroutineInstructionRuleTest.java - subroutine instruction rule V-06
- src/test/java/annotate4j/classfile/validation/rule/AccStrictFlagRuleTest.java - ACC_STRICT flag rule V-09
- src/test/java/annotate4j/classfile/validation/rule/JavaBaseRequiresRuleTest.java - java.base requires rule V-13
- src/test/java/annotate4j/classfile/validation/rule/ModuleConstantRuleTest.java - module constant rule V-14
### Related Functions
- [Corpus Round-Trip, Validation and Resilience Tests](./01-corpus-round-trip-and-resilience.md) - the validator on the corpus
- [Validator Framework](../classfile-validation/01-validator-framework.md) - the framework under test
- [Violations and Validation Context](../classfile-validation/02-violations-and-validation-context.md) - the context and violation types
- [Version Rules](../classfile-validation/04-version-rules.md) and [Structural Rules](../classfile-validation/05-structural-rules.md) - the rules the tests pin

## Implementation Notes
`ValidationFrameworkTest` reaches the validation types by name: it builds the name from the
package of the test class (`PACKAGE`) and loads the types reflectively, and it wraps a rule
set in a `java.lang.reflect.Proxy` to observe which hooks the walk calls and with what
addresses. The rule tests are plain TestNG classes without a shared base: each compiles or
builds its own class file bytes and asserts on the returned `List<Violation>`.
