# Violations and Validation Context Function

## Description

The result type of a validation and the read-only view of the file that the rules build it from.
`Violation` is one finding — the id of the rule, its level, the message in the terms of the
specification and the address of the item in the file. `ValidationContext` is what a rule asks
about the file: the version, an entry of the constant pool through an unsigned index, the name and
flags of a field, method or attribute, and the textual address of any item. Every accessor of the
context answers without throwing on a malformed model.

## Key Features

### Violation

- `public record Violation(String ruleId, Severity severity, String message, String location)`.
- `Violation.Severity` has two values: `ERROR` (the file does not follow the specification; a
  virtual machine that follows it rejects the file) and `WARNING` (nothing rejects the file, but it
  is not what the specification defines for its version — a version the project does not
  guarantee, or a flag the specification does not interpret).
- Locations are addresses such as `"class"`, `"constant_pool #17"`, `"field #2 «name»"`,
  `"method #3 «foo» (I)"`, `"method #3 «foo» (I) / attribute «Code»"` and
  `"attribute «InnerClasses» / classes[2]"`.

### ValidationContext

- `ValidationContext.of(ClassFile classFile)` is the public factory — the class has no public
  constructor; the walk creates one context per validation. A tool that is not a rule of the
  validator but writes the addresses the validator writes — the reference linker of the renaming
  mechanism — builds the address of every site with the address methods of this class.
- The file: `classFile()`, `version()` (`minor_version` and `major_version` of the root as
  unsigned values, a `ClassFileVersion`), and `defines(Class<?> structureType)`, which says
  whether the version of the file defines a structure — a constant by the class its tag selects,
  an attribute by the class its name selects, an instruction by its class. A class that carries no
  `@Since` exists since 45.3 and is defined everywhere.
- The constant pool: `constantPoolSize()` (`constant_pool_count - 1`, placeholders included; 0 when
  the model has no pool), and the accessors `poolEntry`, `utf8`, `className`, `moduleName` and
  `packageName`, each overloaded for an `int` index (from 1), a `short` and a `Short` — a `short`
  holding a `u2` is read as the unsigned value, and a `Short` that is `null` yields `null`.
- `poolEntry` returns `null` for the index 0, an index past the end of the pool and the second
  position of a `CONSTANT_Long_info` or `CONSTANT_Double_info`; the name accessors return `null`
  when the entry is not of the kind they need.
- Names and flags: `classFlags()`, `fieldFlags(Field)`, `methodFlags(Method)` (unsigned, 0 when the
  model has none), `fieldName`, `fieldDescriptor`, `methodName`, `methodDescriptor` (names as the
  constant pool spells them — `<init>` and `<clinit>` are not replaced) and `attributeName`
  (never `null`; the reference `"#<index>"` when the name cannot be resolved).
- Addresses: `classLocation()`, `constantPoolLocation(int)`, `fieldLocation(int, Field)`,
  `methodLocation(int, Method)`, `attributeLocation(String, Attribute)`,
  `recordComponentLocation(String, int, RecordComponentInfo)`, `rowLocation(String, String, int)`
  and `instructionLocation(String, int)`. A number after `#` counts from 1, as the constant pool
  does; an index in brackets is the position in its table, from 0; a name stands between « and »
  and is left out when it cannot be resolved. `methodLocation` prints the argument types of the
  descriptor: `"method #3 «foo» (I)"`.
- `report(ValidationRule rule, String message, String location)` is the one way a rule reports a
  violation; the id and the severity come from the rule.

### AttributeSite

`AttributeSite` names the attribute table an attribute appears in: `CLASS_FILE`, `FIELD`, `METHOD`,
`CODE` and `RECORD_COMPONENT` — the five tables of table 4.7-C of the JVM specification. The walk
passes the site to the attribute hooks, so a rule about what a table may contain or where an
attribute may stand starts there.

## Implementation Notes

The context holds the model, the version, the constant pool list and its violation list, and
nothing else; `defines(Class<?>)` delegates to `ClassFileVersion#defines(Class<?>)`, the one comparison between the
`@Since` of a model class and the version of the file (a preview class file uses the constants and
attributes of the next two releases). Two package-private helpers build the internal-failure
reports: `reportFailure(ValidationRule, String, RuntimeException)` for a rule that threw on an
item and `reportWalkFailure(RuntimeException)` for a walk that failed at `"class"`; both carry the
id `RuleBasedClassFileValidator.INTERNAL_FAILURE_RULE_ID` and the severity `ERROR`. `quoted(String)`
and `argumentsOf(String)` are private static helpers of the address builders; `argumentsOf` takes
the descriptor up to the `)` that ends the argument types.

## Related Documentation

### Technical Details
- [Rule Engine and Walk Design](../../design/classfile-validation/01-rule-engine-and-walk.md) - the address conventions and the resolution rules
### Source Files
- src/main/java/annotate4j/classfile/validation/Violation.java - the record and its `Severity`
- src/main/java/annotate4j/classfile/validation/ValidationContext.java - accessors, address builders and reporting
- src/main/java/annotate4j/classfile/validation/AttributeSite.java - the five attribute tables
### Related Functions
- [Validator Framework](./01-validator-framework.md) - where the context is created and the violations collected
- [Custom Rules](./03-custom-rules.md) - the hooks that receive the context
