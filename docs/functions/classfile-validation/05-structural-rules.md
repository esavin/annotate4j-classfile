# Structural Rules Function

## Description

Rules `S-01` through `S-06` check the clauses of chapter 4 of the JVM specification that depend on
the shape of the structures and not on the version of the class file. They are the ones that speak
about attribute tables, `attribute_length` values, `Code` attributes, the combinations of class
level attributes, constant pool indexes and opcodes. All six are errors, and none of them compares
the file against a version — the version of an attribute is rule `V-04`.

## Key Features

| id | rule class | level | spec | what it checks |
|---|---|---|
| `S-01` | `AttributeLocationRule` | error | table 4.7-C | an attribute standing in a table its name is not defined for (table 4.7-C), and an attribute occurring in one table more often than the specification allows |
| `S-02` | `AttributeLengthRule` | error | §4.7 | the `attribute_length` of a predefined attribute against the exact value or the minimum the specification gives it |
| `S-03` | `CodeAttributeRule` | error | §4.7.3 | a `method_info` that is `native` or `abstract` (and is not a `<clinit>` method) carrying a `Code` attribute, and one that is neither carrying anything other than exactly one `Code` attribute |
| `S-04` | `NestAndSealedClassRule` | error | §§4.7.29, 4.7.31 | the `attributes` table of the class file containing both a `NestHost` and a `NestMembers` attribute, and a `PermittedSubclasses` attribute on a class whose `access_flags` have `ACC_FINAL` set |
| `S-05` | `ReservedOpcodeRule` | error | §§4.9.1, 6.2 | a `code[]` array containing an instruction with a reserved opcode (`breakpoint` 202, `impdep1` 254, `impdep2` 255) or an opcode not documented in section 6.5, and a `code[]` array the model could not decode at all |
| `S-06` | `PoolIndexRule` | error | §§4.1, 4.4.5 | every index into the constant pool — greater than zero, less than `constant_pool_count`, and not the second position of a `CONSTANT_Long_info` or `CONSTANT_Double_info` |

### S-01 — attribute placement and multiplicity

The rule holds two tables: which of the five `AttributeSite` tables each predefined attribute is
defined for (type annotations stand in all five, `Synthetic` and `Deprecated` in the class file, a
field and a method, and so on), and the set of names that may occur at most once in one table.
`Synthetic` and `Deprecated` are not in the second set — the specification gives no "at most one"
for them. An attribute whose name the specification does not define is free to stand anywhere, any
number of times. Violations are reported at the address of the offending attribute.

### S-02 — attribute length

Fixed-length attributes are checked against their exact value (`ConstantValue`, `Signature`,
`SourceFile`, `ModuleMainClass` and `NestHost` two bytes; `EnclosingMethod` four; `Synthetic` and
`Deprecated` zero) and the variable-length ones against the fixed part of their structure —
counters, and for `Code` its `code[]` array and exception table. `StackMapTable` and the
annotations attributes are exempt, as section 4.8 of the specification exempts them, and an
attribute the specification does not define is free. The loader of the project refuses a file whose
`attribute_length` disagrees with the structure it reads, so the rule guards a model that was built
or changed by other means.

### S-05 — reserved and undocumented opcodes

A `code[]` array in which the model could not decode a single instruction — `CodeAttribute.getCode()`
is present while `CodeAttribute.getOperationList()` is `null` — is reported at the address of its
method, because an opcode the model does not know leaves nothing to visit. The opcodes of the old
subroutine mechanism are rule `V-06`, not `S-05`.

### S-06 — constant pool indexes

The widest rule of the module. It covers the index fields of every structure of the model — the
class file, the fields and methods, the constant pool entries, the attributes with what they hold
(the exception table, the annotations and their values, the stack map frames, the local variable
tables) and the directives of the `Module` attribute — and the pool operands of the instructions
(`ldc`, `ldc_w`, `ldc2_w`, `getstatic` through `putfield`, the `invoke` instructions, `new`,
`anewarray`, `checkcast`, `instanceof`, `multianewarray`). A field the specification allows to be
zero is no violation when it is zero: `super_class` of `java.lang.Object`,
`outer_class_info_index` and `inner_name_index` of an `InnerClasses` entry, `method_index` of
`EnclosingMethod`, `module_version_index` and `requires_version_index`, `catch_type` of a catch-all
handler and `name_index` of an unnamed parameter. Not pool indexes and not checked: the slots of
the local variables, the indexes of the `target_info` of the type annotations, and
`bootstrap_method_attr_index`.

## Implementation Notes

`S-06` finds the index fields of the model by the names of the instance fields and by a short table
of the fields whose name does not end in `Index` — `catchType` of `ExceptionTable`,
`bootstrapMethodRef` and `bootstrapArguments` of `BootstrapMethod`, and the `classes` lists of
`NestMembersAttribute` and `PermittedSubclassesAttribute` — and it excludes a table of fields whose
name says index but which address something else (`thisClassIndex` of `Method`, which the root of
the model injects, `bootstrapMethodAttrIndex` of `CommonDynamicInfo`, and the positional indexes of
the type annotation targets). It recurses into the model itself, without descending into the types
the walk delivers to the hooks on their own (`ConstantPoolItem`, `Field`, `Method`, `Attribute`,
`RecordComponentInfo`, the `Module` directive rows, `InnerClass`, `BootstrapMethod`, `Operation`
and `OperationList`); the lists of instance fields and of delivered elements are computed once and
cached in `ConcurrentHashMap`s, the only state the rule holds. A structure the project adds later
is covered without a change here as long as it names its index field accordingly.

`S-01`, `S-02`, `S-04` work from the attribute name as `ValidationContext.attributeName` spells it,
`S-03` and `S-05` from the list of the method's attributes, and `S-04` reports at the address of
the attribute it quotes (`NestMembers`, `PermittedSubclasses`). `AttributeLocationRule`,
`AttributeLengthRule` and `ReservedOpcodeRule` hold their data in private static tables keyed by the
attribute name or the opcode.

## Related Documentation

### Technical Details
- [Rule Engine and Walk Design](../../design/classfile-validation/01-rule-engine-and-walk.md) - the walk that feeds the attribute tables and the decoded instructions
### Source Files
- src/main/java/annotate4j/classfile/validation/rule/AttributeLocationRule.java - `S-01`
- src/main/java/annotate4j/classfile/validation/rule/AttributeLengthRule.java - `S-02`
- src/main/java/annotate4j/classfile/validation/rule/CodeAttributeRule.java - `S-03`
- src/main/java/annotate4j/classfile/validation/rule/NestAndSealedClassRule.java - `S-04`
- src/main/java/annotate4j/classfile/validation/rule/ReservedOpcodeRule.java - `S-05`
- src/main/java/annotate4j/classfile/validation/rule/PoolIndexRule.java - `S-06`
### Related Functions
- [Version Rules](./04-version-rules.md) - the `V-` rules, which depend on the version of the file
- [Custom Rules](./03-custom-rules.md) - the hooks these rules are built from
