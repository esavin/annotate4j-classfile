# Rule Engine and Walk Design

## Overview

The module separates three things: what a rule says (`ValidationRule` + one class per rule), how
the model is visited (`ClassFileWalker`), and what the rules are told about the file
(`ValidationContext`). `RuleBasedClassFileValidator` is the glue that holds the three together for
one validation. The shape has two consequences that the whole package is written around: a rule is
added without touching the walk, and a malformed model can be validated without a catch block —
neither the walk nor a rule is allowed to throw at the caller.

## Architecture / Components

### The validator

**File:** src/main/java/annotate4j/classfile/validation/RuleBasedClassFileValidator.java
**Purpose:** implements `ClassFileValidator`, owns the rule list and the failure id.
**API / Interface:**

```java
public static final String INTERNAL_FAILURE_RULE_ID = "V-INT";
```
```java
List<Violation> validate(ClassFile classFile);
```
(the latter from `ClassFileValidator`, which the class implements). The default constructor takes
the private `defaultRules()` list of the whole library; the two other constructors take a
`ValidationRule...` array or a `List<ValidationRule>`, copied with `List.copyOf`. `rules()` returns
that immutable list. The class has no mutable state, so one instance can be shared between threads.

### The walk

**File:** src/main/java/annotate4j/classfile/validation/ClassFileWalker.java
**Purpose:** the single traversal of the model; the only place that fixes the order of the file and
the address of every item. It is package-private and is created per validation.
**API / Interface:** the order is `walk()`, then the members; the per-rule call is guarded:

```java
private void dispatch(String location, Hook hook) {
    for (ValidationRule rule : rules) {
        try {
            hook.call(rule, location);
        } catch (RuntimeException e) {
            context.reportFailure(rule, location, e);
        }
    }
}
```

The traversal order is: the class file (`checkClassFile`), the constant pool entry by entry (the
placeholder second position of a `CONSTANT_Long_info` / `CONSTANT_Double_info` is skipped), the
fields each with its attribute table, the methods each with its attribute table, and finally the
attribute table of the class file. Inside an attribute table the table itself (`checkAttributes`)
comes before the attributes (`checkAttribute`), and an attribute that holds structure is walked
after the attribute itself: a `Code` attribute yields its decoded instructions
(`checkOperation`, addressed by the offset of the opcode) and then its own attribute table; a
`Module` attribute yields its four directive tables; `InnerClasses` and `BootstrapMethods` yield
their rows; a `Record` attribute yields its components and then the attribute table of each
component. Nothing is looked up beyond the lists of the model: a missing list counts as empty and a
`null` element is skipped.

### The rule

**File:** src/main/java/annotate4j/classfile/validation/ValidationRule.java
**Purpose:** the extension point — `String id()`, `Violation.Severity severity()` and fourteen
`default` hooks, one per item the walk can visit.
**API / Interface:**

```java
default void checkAttributes(AttributeSite site, List<Attribute> attributes, String location, ValidationContext context) {
}
```
```java
default void checkOperation(CodeAttribute code, int index, Operation operation, String location, ValidationContext context) {
}
```

A rule implements the two abstract methods and overrides only the hooks its clause is about; the
rest inherit an empty body. The contract written into the interface Javadoc is that a hook must not
throw and must not trust the model: an index that leads nowhere is an ordinary case in a malformed
file, an item the rule cannot resolve is skipped, and the validity of the indexes themselves is
rule `S-06`.

### The context

**File:** src/main/java/annotate4j/classfile/validation/ValidationContext.java
**Purpose:** the answers about the file, the address builders and the violation list of one
validation. Package-private constructor, so a validation always goes through the validator; the
public static `of(ClassFile)` is there for tools that are not rules but must write the same
addresses.
**API / Interface:**

```java
ValidationContext(ClassFile classFile) {
    this.classFile = classFile;
    this.version = ClassFileVersion.of(classFile);
    this.constantPool = classFile.getConstantPoolList();
}
```
```java
public void report(ValidationRule rule, String message, String location) {
    violations.add(new Violation(rule.id(), rule.severity(), message, location));
}
```

Every index accessor is overloaded for `int`, `short` and `Short` and reads the `short` as the
unsigned `u2` it is, because the model keeps the pool indexes of the file in signed `short`
fields; `poolEntry` answers `null` for 0, for an index past the end and for a placeholder position,
and the name accessors answer `null` when the entry is not of the kind they need. That is what lets
a rule query the context without a bounds check.

### The violation and the attribute site

**File:** src/main/java/annotate4j/classfile/validation/Violation.java
**Purpose:** the immutable finding — a record, so the four items are its whole state.
**API / Interface:**

```java
public record Violation(String ruleId, Severity severity, String message, String location) {
```

**File:** src/main/java/annotate4j/classfile/validation/AttributeSite.java
**Purpose:** the enum of the five attribute tables of table 4.7-C (`CLASS_FILE`, `FIELD`, `METHOD`,
`CODE`, `RECORD_COMPONENT`), passed to `checkAttributes` and `checkAttribute` so a rule about
placement or multiplicity starts from the table it is looking at.

### The rule library

**File:** src/main/java/annotate4j/classfile/validation/rule
**Purpose:** 22 rule classes and one package-private helper. `MajorVersionRangeRule` through
`UnassignedAccessFlagRule` are the version rules `V-01` to `V-16`; `AttributeLocationRule` through
`ReservedOpcodeRule` are the structural rules `S-01` to `S-06`; `ConstantKinds` spells the kind of a
constant pool entry for the messages of the rules that report what an index addresses.

## Design Decisions

- **One walk, many rules.** The traversal exists once and knows every item type of the model; a rule
  only declares which items it cares about. A new rule therefore costs one class and no change to
  the traversal, and the address of an item is built in one place, so two rules never spell the same
  item differently.
- **The context absorbs the malformed model.** The model is read from an untrusted byte stream and
  keeps pool indexes as `u2` in a `short`, where a value from 32768 on is negative. Rather than
  make every rule sign-correct and bounds-check, the context reads the indexes unsigned and answers
  `null` instead of throwing. Skipping an unresolved item is the documented behaviour, and the
  missing index check is rule `S-06`.
- **Failures are separated from violations.** A rule that throws, or a walk that fails, is reported
  under the validator-owned id `V-INT` with severity `ERROR`, naming the failing rule and the
  address of the item; the walk continues and what the rules found before stands. This keeps a bug
  in one rule from hiding the answer of the other twenty-one and keeps it distinguishable from a
  clause of the specification.
- **Severity is the rule's, not the caller's.** `ERROR` is reserved for a file a virtual machine
  that follows the specification rejects; a version the project does not guarantee (`V-01`) and a
  bit a virtual machine ignores (`V-09`, `V-16`) are `WARNING`. The level is fixed in the rule
  class, so a violation's severity is decided in one place.
- **Version-neutral rules and version rules are one list.** The `V-` rules ask
  `ValidationContext.defines(Class<?>)` (`ClassFileVersion#defines`) about a model class instead of
  keeping their own tables, so the `@Since` of a model class is the single source of the version of a
  constant or an attribute; the `S-` rules do not read the version at all.
- **Reflection for the widest rule.** `PoolIndexRule` (`S-06`) walks the instance fields of the model
  by name, with a short table of the fields whose name does not end in `Index` and of the ones that
  are excluded, and it caches the per-class field lists in `ConcurrentHashMap`s. The alternative — a
  hand-written check per structure — would have to be updated for every structure the model gains.

## Source Files

- src/main/java/annotate4j/classfile/validation/ClassFileValidator.java - the `validate` interface of the module
- src/main/java/annotate4j/classfile/validation/RuleBasedClassFileValidator.java - rule list, default rule set, `V-INT`
- src/main/java/annotate4j/classfile/validation/ClassFileWalker.java - the single walk and the per-hook guard
- src/main/java/annotate4j/classfile/validation/ValidationRule.java - the fourteen hooks and their contract
- src/main/java/annotate4j/classfile/validation/ValidationContext.java - accessors, address builders, reporting
- src/main/java/annotate4j/classfile/validation/Violation.java - the finding record
- src/main/java/annotate4j/classfile/validation/AttributeSite.java - the five attribute tables
- src/main/java/annotate4j/classfile/validation/rule - the 22 rules and the `ConstantKinds` helper

## Related Documentation

- [classfile-validation Functions](../../functions/classfile-validation.md) - what the module does from the user's side
- [classfile-validation Design Index](../classfile-validation.md) - the design index of the module
