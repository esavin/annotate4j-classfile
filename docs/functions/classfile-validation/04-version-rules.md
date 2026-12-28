# Version Rules Function

## Description

Rules `V-01` through `V-16` check the clauses of chapter 4 of the JVM specification that depend on
the version of the class file: which constants, attributes, flags and instructions a file of that
version may contain. Each rule is one class of `annotate4j.classfile.validation.rule` with the id
and the severity below; the id of every violation is the id of its rule. Three of the sixteen are
warnings — `V-01` for a version outside the range the project supports and `V-09` and `V-16` for
bits that a virtual machine ignores — the rest are errors. The version compared against is always
the version read from the root of the model, through `ValidationContext.version()` and, for the
structures of the model, `ValidationContext.defines(Class<?>)`.

## Key Features

| id | rule class | level | spec | what it checks |
|---|---|---|---|
| `V-01` | `MajorVersionRangeRule` | warning | §4.1 | the `major_version` is outside the supported 48.0 through 69.0 — below it the file is read without guarantee, above it the file is newer than the specification the model is built from |
| `V-02` | `MinorVersionRule` | error | §4.1 | for a `major_version` of 56 or above, the `minor_version` must be 0 or 65535 (a preview class file) |
| `V-03` | `ConstantPoolTagRule` | error | §4.4 | a constant pool entry whose tag is first defined in a version later than the file's (tags 15, 16, 18 since 51.0; 19, 20 since 53.0; 17 since 55.0; the rest since 45.3) |
| `V-04` | `PredefinedAttributeRule` | error | §4.7 | an attribute with a predefined name, in a version that does not define it; an attribute the specification does not define is read into `UnknownAttribute`, carries no `@Since` and is never reported |
| `V-05` | `InvokeDynamicRule` | error | §§4.4, 6.5 | the operand of an `invokedynamic` instruction that does not address a `CONSTANT_InvokeDynamic_info`, and the instruction itself in a file below 51.0 |
| `V-06` | `SubroutineInstructionRule` | error | §4.9.1 | an instruction with the opcode `jsr`, `ret` or `jsr_w` in a file of 51.0 or above |
| `V-07` | `ClassInitializerRule` | error | §4.6 | a method named `<clinit>` without `ACC_STATIC` from 51.0 on, and one that takes arguments from 53.0 on |
| `V-08` | `InterfaceMethodFlagsRule` | error | §4.6 | the flags of a method of an interface (`ACC_INTERFACE` set): below 52.0 `ACC_PUBLIC` and `ACC_ABSTRACT` must be set, from 52.0 on exactly one of `ACC_PUBLIC` and `ACC_PRIVATE`; in every version no `ACC_PROTECTED`, `ACC_FINAL`, `ACC_SYNCHRONIZED` or `ACC_NATIVE`; a `<clinit>` method is exempt |
| `V-09` | `AccStrictFlagRule` | warning | §4.6 | the value `0x0800` of a method's `access_flags` outside major versions 46 through 60, where it is `ACC_STRICT` but unassigned |
| `V-10` | `LoadableConstantRule` | error | table 4.4-C, §4.9.1 | the operand of `ldc` / `ldc_w` addressing a constant not loadable in the version (table 4.4-C), or a `CONSTANT_Long`, `CONSTANT_Double` or a `CONSTANT_Dynamic` with descriptor `J` or `D`; and the operand of `ldc2_w` addressing anything else |
| `V-11` | `MethodHandleReferenceRule` | error | §4.4.8 | the `reference_kind` of a `CONSTANT_MethodHandle_info` outside 1 to 9, and a `reference_index` of the wrong kind for it (a `CONSTANT_InterfaceMethodref_info` is accepted for the kinds `REF_invokeStatic` and `REF_invokeSpecial` only from 52.0 on) |
| `V-12` | `InterfaceMethodInvocationRule` | error | §4.9.1 | the operand of `invokespecial` / `invokestatic` addressing a `CONSTANT_InterfaceMethodref_info` in a file below 52.0 |
| `V-13` | `JavaBaseRequiresRule` | error | §4.7.25 | in a file of 54.0 or above, an entry of the `requires` table of a `Module` attribute that names `java.base` with `ACC_STATIC_PHASE` (`0x0040`) set, unless the current module is `java.base` |
| `V-14` | `ModuleConstantRule` | error | §§4.4.11, 4.4.12 | a `CONSTANT_Module_info` or `CONSTANT_Package_info` in the pool of a file whose `access_flags` have no `ACC_MODULE` (`0x8000`) flag; the rule holds in every version |
| `V-15` | `InnerClassesOuterClassRule` | error | §4.7.6 | an `InnerClasses` entry with `inner_name_index` 0 whose `outer_class_info_index` is not 0, in a file of 51.0 or above |
| `V-16` | `UnassignedAccessFlagRule` | warning | §4.1 | an access flag not assigned in the version of the file: `ACC_SYNTHETIC`, `ACC_ANNOTATION`, `ACC_ENUM`, `ACC_BRIDGE`, `ACC_VARARGS` from 49.0; `ACC_MANDATED` of a method parameter from 52.0; `ACC_MODULE` and the `ACC_SYNTHETIC` and `ACC_MANDATED` of a `Module` directive from 53.0 |

## Implementation Notes

`V-03` and `V-04` do not carry a table of versions of their own: `V-03` asks
`context.defines(entry.getClass())` for the position of a constant pool entry and `V-04` asks the
same of the attribute, and a class without a `@Since` exists since 45.3;
`ClassFileVersion.introducedIn(Class<?>)` supplies the version named in the message.
`ValidationContext.defines` is `ClassFileVersion#defines(Class<?>)`, which also knows that a preview
class file uses the constants and attributes of the next two releases, so `V-02` and the two of them
agree on what a preview file may hold.

Rules that read a constant pool index (`V-05`, `V-10`, `V-11`, `V-12`, `V-13`) skip an operand that
leads nowhere in the pool — the validity of the indexes is rule `S-06`, so the two never report the
same item. `V-09` owns the bit `0x0800` of a method and `V-16` deliberately has no row for it;
`V-16` has no `ACC_RECORD` row either, since table 4.1-B of the specification knows no such flag.
`V-07` and `V-08` both exempt the class or interface initialization method from the rules about
legal combinations of flags, and `V-07` follows the dating of section 2.9.2 of the specification
for the two `<clinit>` requirements. `ConstantKinds.of` is used by `V-05` (and the other rules that
report a kind) for the name of the kind in the message.

## Related Documentation

### Technical Details
- [Rule Engine and Walk Design](../../design/classfile-validation/01-rule-engine-and-walk.md) - how a rule receives the items and the context
### Source Files
- src/main/java/annotate4j/classfile/validation/rule/MajorVersionRangeRule.java - `V-01`
- src/main/java/annotate4j/classfile/validation/rule/MinorVersionRule.java - `V-02`
- src/main/java/annotate4j/classfile/validation/rule/ConstantPoolTagRule.java - `V-03`
- src/main/java/annotate4j/classfile/validation/rule/PredefinedAttributeRule.java - `V-04`
- src/main/java/annotate4j/classfile/validation/rule/InvokeDynamicRule.java - `V-05`
- src/main/java/annotate4j/classfile/validation/rule/SubroutineInstructionRule.java - `V-06`
- src/main/java/annotate4j/classfile/validation/rule/ClassInitializerRule.java - `V-07`
- src/main/java/annotate4j/classfile/validation/rule/InterfaceMethodFlagsRule.java - `V-08`
- src/main/java/annotate4j/classfile/validation/rule/AccStrictFlagRule.java - `V-09`
- src/main/java/annotate4j/classfile/validation/rule/LoadableConstantRule.java - `V-10`
- src/main/java/annotate4j/classfile/validation/rule/MethodHandleReferenceRule.java - `V-11`
- src/main/java/annotate4j/classfile/validation/rule/InterfaceMethodInvocationRule.java - `V-12`
- src/main/java/annotate4j/classfile/validation/rule/JavaBaseRequiresRule.java - `V-13`
- src/main/java/annotate4j/classfile/validation/rule/ModuleConstantRule.java - `V-14`
- src/main/java/annotate4j/classfile/validation/rule/InnerClassesOuterClassRule.java - `V-15`
- src/main/java/annotate4j/classfile/validation/rule/UnassignedAccessFlagRule.java - `V-16`
### Related Functions
- [Structural Rules](./05-structural-rules.md) - the `S-` rules, which do not depend on the version of the file
- [Validator Framework](./01-validator-framework.md) - the default rule set these rules are part of
