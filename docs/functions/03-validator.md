# Validator Function

## Description

Checks a loaded class file against the rules of the JVM specification that depend on the
version of the file or on the shape of its structures, and reports every violation with
its address in the file. The validator works on the model as it was read — the version
comes from the root of the tree, nothing is injected into the model — and a file of any
version is validated the same way. Bytecode verification (chapter 4, sections 4.9 and
4.10 of the specification) is not part of it.

## Key Features

- **Entry point.** `RuleBasedClassFileValidator.validate(ClassFile)` returns the
  violations in the order of the walk; empty when the file has none, never `null`:
  ```java
  List<Violation> violations = new RuleBasedClassFileValidator().validate(classFile);
  ```
- **A finding.** `Violation` is a record `(ruleId, severity, message, location)`. The
  severity is `ERROR` — a virtual machine that follows the specification rejects the
  file — or `WARNING` — nothing rejects the file, but it is not what the specification
  defines for its version: a version the project does not guarantee, a flag the
  specification no longer interprets.
- **Addresses.** The location is built by `ValidationContext`, so every rule writes an
  address the same way: `class`, `constant_pool #17`, `field #2 «name»`,
  `method #3 «foo» (I)`, `method #3 «foo» (I) / attribute «Code»`,
  `method #3 «foo» (I) / attribute «Code» / code[12]`,
  `attribute «InnerClasses» / classes[2]`, `attribute «Module» / requires[0]`. A number
  after `#` counts from 1, as the constant pool does; an index in brackets is the
  position in its table, from 0; a name stands between « and » and is left out when it
  cannot be resolved.
- **A set of independent rules and one walk.** The validator holds a list of
  `ValidationRule` objects and walks the loaded tree once (`ClassFileWalker`): the class
  file, the constant pool, the fields and the methods with their attributes and the
  instructions of every `Code` attribute, the attributes of the class file, the rows of
  the tables an attribute holds (`Module`, `InnerClasses`, `BootstrapMethods`, `Record`).
  For every item it calls the matching hook of every rule with the address of the item.
  A rule overrides only the hooks it needs. `rules()` gives the rules in the order their
  hooks are called; a constructor takes another set.
- **A rule never throws and never trusts the model.** An index of the model is a `u2` in
  a `short` and may lead nowhere in a malformed file. `ValidationContext` answers every
  question about the file without throwing: `poolEntry` gives `null` for an index that is
  0, past the end of the pool or the second position of a `CONSTANT_Long_info`, and so do
  the name and flag accessors. An item a rule cannot resolve is skipped — the validity of
  the indexes is a rule of its own (S-06). A rule that fails, or a walk that fails, is
  reported under the id `V-INT` (`RuleBasedClassFileValidator.INTERNAL_FAILURE_RULE_ID`)
  with the address of the item, and the walk goes on: it points at a bug in a rule, not
  at the file.
- **No state.** The validator holds no state between calls: it can be shared and used
  from several threads.
- **The addresses for other tools.** `ValidationContext.of(ClassFile)` gives the context
  that builds the addresses to a tool that is not a rule: the reference linker of the
  renaming mechanism (`Reference Linker` in `annotate4j-classfile-manipulator`) addresses
  every index of a class file the way the validator addresses a violation, so that a
  report of the one and a report of the other name the same place the same way.
- **The five attribute tables.** `AttributeSite` names the tables an attribute can be
  defined for: the class file, a field, a method, a `Code` attribute, a record
  component (table 4.7-C of the specification).
- **A new rule is a new class.** It implements `ValidationRule` — `id()`, `severity()`
  and the hooks it needs — and is given to a constructor of the validator, or added to
  the list of the default constructor; the walk stays as it is. The hooks are
  `checkClassFile`, `checkConstantPoolEntry`, `checkField`, `checkMethod`,
  `checkAttributes`, `checkAttribute`, `checkRecordComponent`, `checkRequires`,
  `checkExports`, `checkOpens`, `checkProvides`, `checkInnerClass`,
  `checkBootstrapMethod` and `checkOperation`.
- **The corpus is the oracle.** No rule reports an error on any file of the test corpus,
  and a warning on a correct file is a bug of the rule
  (`src/test/java/annotate4j/classfile/tests/corpus/CorpusValidationTest.java`).
- **How S-06 finds its index fields.** By the name — a field whose name contains `Index`
  holds an index into the constant pool — and by a short table of the fields whose name
  does not say so: `catch_type` of an exception table row, the reference and the
  arguments of a bootstrap method, and the `classes` lists of `NestMembers` and of
  `PermittedSubclasses`. The two lists were missing from the table until the audit of the
  renaming mechanism (`Reference Linker` in `annotate4j-classfile-manipulator`) found that the
  heuristic skipped them; an index that leads nowhere in them is reported like any other.
- **S-06 does not look through the pool by the reference of a structure.** Every
  structure that reads an index — the class file, an entry, a field, a method, an
  attribute, an instruction — refers to the constant pool of its file. The recursion of
  the rule does not look through a list whose declared elements the walk delivers
  itself: `List<ConstantPoolItem>` is the pool, whose every entry the walk hands to
  `checkConstantPoolEntry`, and the lists of fields, methods and attributes are
  delivered the same way. Looking through the pool for every structure that refers to
  it read the pool once per entry, per field, per method, per attribute and per
  instruction — the square of the size of the pool: 160 seconds on a file whose pool
  is full (65 534 entries), which the sweep of the class renaming
  (`RenameSweep` in `annotate4j-classfile-manipulator`) met; the rule takes a tenth of a second on
  that file now, and its time grows with the size of the file
  (`src/test/java/annotate4j/classfile/validation/rule/PoolIndexRuleTest.java`).

## The rules

The level and the paragraphs of the specification are those of the rule table of
`README.md`; `DocumentationTest` compares the two tables with the rules of the code.

| id | level | JVM spec | rule | what it checks |
|---|---|---|---|---|
| V-01 | warning | §4.1 | `MajorVersionRangeRule` | the major version is outside the supported 48–69 |
| V-02 | error | §4.1 | `MinorVersionRule` | from 56.0 on, the minor version is not 0 or 65535 (preview) |
| V-03 | error | §4.4 | `ConstantPoolTagRule` | a constant pool tag not defined in the version of the file |
| V-04 | error | §4.7 | `PredefinedAttributeRule` | a predefined attribute in a version that does not define it |
| V-05 | error | §§4.4, 6.5 | `InvokeDynamicRule` | the operand of `invokedynamic`, and the instruction below 51.0 |
| V-06 | error | §4.9.1 | `SubroutineInstructionRule` | `jsr`/`ret` and the other subroutine instructions from 51.0 on |
| V-07 | error | §4.6 | `ClassInitializerRule` | a `<clinit>` without ACC_STATIC (51.0+), with arguments (53.0+) |
| V-08 | error | §4.6 | `InterfaceMethodFlagsRule` | the flags of a method of an interface |
| V-09 | warning | §4.6 | `AccStrictFlagRule` | 0x0800 of a method outside the major versions 46–60 (ACC_STRICT) |
| V-10 | error | table 4.4-C, §4.9.1 | `LoadableConstantRule` | a constant not loadable by `ldc`/`ldc_w`/`ldc2_w` in the version |
| V-11 | error | §4.4.8 | `MethodHandleReferenceRule` | the reference kind of a `CONSTANT_MethodHandle_info` |
| V-12 | error | §4.9.1 | `InterfaceMethodInvocationRule` | an interface method reference of `invokespecial`/`invokestatic` below 52.0 |
| V-13 | error | §4.7.25 | `JavaBaseRequiresRule` | from 54.0 on, not exactly one `requires java.base` entry |
| V-14 | error | §§4.4.11, 4.4.12 | `ModuleConstantRule` | `CONSTANT_Module`/`CONSTANT_Package` without ACC_MODULE |
| V-15 | error | §4.7.6 | `InnerClassesOuterClassRule` | an anonymous `InnerClasses` entry that names an outer class |
| V-16 | warning | §4.1 | `UnassignedAccessFlagRule` | an access flag not assigned in the version of the file |
| S-01 | error | table 4.7-C | `AttributeLocationRule` | an attribute in a table it is not defined for, or too often |
| S-02 | error | §4.7 | `AttributeLengthRule` | the `attribute_length` of a predefined attribute |
| S-03 | error | §4.7.3 | `CodeAttributeRule` | a `Code` attribute on a native/abstract method, or none on the others |
| S-04 | error | §§4.7.29, 4.7.31 | `NestAndSealedClassRule` | `NestHost` with `NestMembers`; `PermittedSubclasses` on a final class |
| S-05 | error | §§4.9.1, 6.2 | `ReservedOpcodeRule` | a reserved or undocumented opcode in a `code[]` array |
| S-06 | error | §§4.1, 4.4.5 | `PoolIndexRule` | an index into the constant pool that leads nowhere |

The rules `V-01` to `V-16` depend on the version of the file — what the tables of
chapter 4 define in which version — and the rules `S-01` to `S-06` are structural: they
hold in every version. The version of a constant, an attribute or an instruction is the
`@Since` of the class it is read into, compared with the version of the file by
`ClassFileVersion.defines`.

## Related Documentation

### Technical Details
- [One Model for Every Version](../design/01-one-model-for-every-version.md) - the `@Since` metadata the version rules are built on, and why the validator is separate from the loader
- [Test Corpus](../design/02-test-corpus.md) - the corpus tests of the validator

### Source Files
- src/main/java/annotate4j/classfile/validation/ClassFileValidator.java - the contract: `List<Violation> validate(ClassFile classFile)`
- src/main/java/annotate4j/classfile/validation/RuleBasedClassFileValidator.java - the validator: the default rules, the walk, the internal failure id
- src/main/java/annotate4j/classfile/validation/ValidationRule.java - the hooks of a rule
- src/main/java/annotate4j/classfile/validation/ValidationContext.java - safe access to the file and the addresses
- src/main/java/annotate4j/classfile/validation/Violation.java - a finding and its two severities
- src/main/java/annotate4j/classfile/validation/AttributeSite.java - the five attribute tables
- src/main/java/annotate4j/classfile/validation/ClassFileWalker.java - the one walk of the tree
- src/main/java/annotate4j/classfile/validation/rule/MajorVersionRangeRule.java - rule V-01
- src/main/java/annotate4j/classfile/validation/rule/MinorVersionRule.java - rule V-02
- src/main/java/annotate4j/classfile/validation/rule/ConstantPoolTagRule.java - rule V-03
- src/main/java/annotate4j/classfile/validation/rule/PredefinedAttributeRule.java - rule V-04
- src/main/java/annotate4j/classfile/validation/rule/InvokeDynamicRule.java - rule V-05
- src/main/java/annotate4j/classfile/validation/rule/SubroutineInstructionRule.java - rule V-06
- src/main/java/annotate4j/classfile/validation/rule/ClassInitializerRule.java - rule V-07
- src/main/java/annotate4j/classfile/validation/rule/InterfaceMethodFlagsRule.java - rule V-08
- src/main/java/annotate4j/classfile/validation/rule/AccStrictFlagRule.java - rule V-09
- src/main/java/annotate4j/classfile/validation/rule/LoadableConstantRule.java - rule V-10
- src/main/java/annotate4j/classfile/validation/rule/MethodHandleReferenceRule.java - rule V-11
- src/main/java/annotate4j/classfile/validation/rule/InterfaceMethodInvocationRule.java - rule V-12
- src/main/java/annotate4j/classfile/validation/rule/JavaBaseRequiresRule.java - rule V-13
- src/main/java/annotate4j/classfile/validation/rule/ModuleConstantRule.java - rule V-14
- src/main/java/annotate4j/classfile/validation/rule/InnerClassesOuterClassRule.java - rule V-15
- src/main/java/annotate4j/classfile/validation/rule/UnassignedAccessFlagRule.java - rule V-16
- src/main/java/annotate4j/classfile/validation/rule/AttributeLocationRule.java - rule S-01
- src/main/java/annotate4j/classfile/validation/rule/AttributeLengthRule.java - rule S-02
- src/main/java/annotate4j/classfile/validation/rule/CodeAttributeRule.java - rule S-03
- src/main/java/annotate4j/classfile/validation/rule/NestAndSealedClassRule.java - rule S-04
- src/main/java/annotate4j/classfile/validation/rule/ReservedOpcodeRule.java - rule S-05
- src/main/java/annotate4j/classfile/validation/rule/PoolIndexRule.java - rule S-06
- src/main/java/annotate4j/classfile/validation/rule/ConstantKinds.java - the names of the kinds of constants for the messages
- src/main/java/annotate4j/classfile/version/ClassFileVersion.java - a version and what it defines
- src/test/java/annotate4j/classfile/validation/ValidationFrameworkTest.java - TestNG test: the walk, the hooks, the context, a malformed model never throws
- src/test/java/annotate4j/classfile/validation/ValidatorOnCorrectFilesTest.java - TestNG test: nothing is reported on a correct file of any version
- src/test/java/annotate4j/classfile/tests/corpus/CorpusValidationTest.java - TestNG test over the corpus: no error, no warning
- src/test/java/annotate4j/classfile/tests/ClassFileValidatorTest.java - TestNG test over the contract

### Related Functions
- [Class File Loading and Dumping](./01-class-file-loading-and-dumping.md) - reads the model this function checks
- [Instruction Layer](./02-instruction-layer.md) - the instructions the rules S-05 and V-06 visit

## Implementation Notes

The example below validates its own class file. It is compiled and executed by
`DocumentationTest` (`src/test/java/annotate4j/classfile/tests/docs/DocumentationTest.java`),
so it always matches the current public API:

```java
import annotate4j.classfile.ClassFileDescriptor;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.validation.RuleBasedClassFileValidator;
import annotate4j.classfile.validation.Violation;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;

public class ValidateExample {

    public static void main(String[] args) throws Exception {
        byte[] bytes;
        try (InputStream in = ValidateExample.class.getResourceAsStream("ValidateExample.class")) {
            bytes = in.readAllBytes();
        }
        ClassFile classFile = (ClassFile) new ClassFileDescriptor().getLoader(new ByteArrayInputStream(bytes)).load();

        RuleBasedClassFileValidator validator = new RuleBasedClassFileValidator();
        List<Violation> violations = validator.validate(classFile);
        for (Violation violation : violations) {
            System.out.println(violation.severity() + " " + violation.ruleId() + " at "
                    + violation.location() + ": " + violation.message());
        }
        if (!violations.isEmpty()) {
            throw new AssertionError("the class file of this example was written by javac and must be valid");
        }
        System.out.println("no violations from " + validator.rules().size() + " rules; the id of an internal"
                + " failure of the validator is " + RuleBasedClassFileValidator.INTERNAL_FAILURE_RULE_ID);
    }
}
```

A rule of the version of the file reads the version from the context and asks what it
defines; a rule of the shape of a structure reads the model through the accessors of the
context, which never throw:

```java
ClassFileVersion version = context.version();
if (version.isSupported()) {
    return;
}
```

```java
public static ValidationContext of(ClassFile classFile)
public boolean defines(Class<?> structureType)
public ConstantPoolItem poolEntry(short index)
public String utf8(short index)
public String className(short index)
public String methodLocation(int index, Method method)
public String attributeLocation(String ownerLocation, Attribute attribute)
public String instructionLocation(String ownerLocation, int offset)
```

---
*Last updated: 2026-12-11*
*Areas: annotate4j.classfile.validation*
