# Class File Validation

The `annotate4j.classfile.validation` package checks a loaded `ClassFile` model against the
structural clauses of chapter 4 of the JVM specification (SE 25) and reports every finding as a
`Violation`. The public surface is small: `ClassFileValidator` declares the single entry point
`validate(ClassFile)`, and `RuleBasedClassFileValidator` implements it as a set of independent
`ValidationRule` objects plus one walk of the model tree (`ClassFileWalker`). Each rule is a
package class in `annotate4j.classfile.validation.rule` that carries an id and a severity and
overrides only the hooks it needs — `checkClassFile`, `checkConstantPoolEntry`, `checkField`,
`checkMethod`, `checkAttributes`, `checkAttribute`, the row hooks of the attributes that hold
tables (`Module`, `InnerClasses`, `BootstrapMethods`, `Record`) and `checkOperation` for the
decoded instructions of a `Code` attribute. All shared knowledge about the file (the version,
unsigned constant pool indexes, resolved names and flags, and the address of every item) is
served by `ValidationContext`, so a rule never touches a raw index and never throws on a
malformed model: an item a rule cannot resolve is skipped, and a rule that does throw is
reported under the validator-owned id `V-INT`. The rule ids run from `V-01` to `V-16` for the
clauses that depend on the version of the file and from `S-01` to `S-06` for the structural
ones; bytecode verification (sections 4.9 and 4.10 of the specification) is not part of the
module.

## Documents

- [Validator Framework](./classfile-validation/01-validator-framework.md) - `ClassFileValidator`, `RuleBasedClassFileValidator`, the default rule set and the single walk of the model
- [Violations and Validation Context](./classfile-validation/02-violations-and-validation-context.md) - the `Violation` record, `Severity`, the unsigned pool/name/flag accessors and the address builders of `ValidationContext`
- [Custom Rules](./classfile-validation/03-custom-rules.md) - the `ValidationRule` extension point: its hooks, their addresses and the contract a rule must keep
- [Version Rules](./classfile-validation/04-version-rules.md) - rules `V-01` through `V-16`: what a class file of a given version may contain
- [Structural Rules](./classfile-validation/05-structural-rules.md) - rules `S-01` through `S-06`: attribute placement and length, `Code` attributes, class-level attribute combinations, constant pool indexes and reserved opcodes

## Design

- [Rule Engine and Walk Design](../design/classfile-validation/01-rule-engine-and-walk.md) - how the rule interface, the walk, the context and the violation list fit together
- [Design index](../design/classfile-validation.md)
