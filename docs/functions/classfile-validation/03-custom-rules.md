# Custom Rules Function

## Description

`ValidationRule` is the extension point of the module: one rule is one class implementing the
interface, holding the id and the level the project gives the clause, and overriding only the
hooks it needs — the rest do nothing. The walk of `RuleBasedClassFileValidator` calls the hook of
every rule for every item the hook is about, with the item and the address of the item already
built; the rule reports what it finds through `ValidationContext.report`. A new rule is a new class
of this interface and the walk stays as it is.

## Key Features

- Two abstract methods: `String id()` (for example `"V-03"`) and `Violation.Severity severity()`
  (`ERROR` or `WARNING`).
- Fourteen hooks, all `default` and empty, called in this order for each item of the file:

| hook | item | address |
|---|---|---|
| `checkClassFile(ClassFile, String, ValidationContext)` | the class file itself, before anything else | `class` |
| `checkConstantPoolEntry(int, ConstantPoolItem, String, ValidationContext)` | one pool entry; the second position of a `CONSTANT_Long_info` or `CONSTANT_Double_info` is a placeholder and is not visited | `constant_pool #<n>`, from 1 |
| `checkField(int, Field, String, ValidationContext)` | one field, before its attributes | `field #<n> «name»` |
| `checkMethod(int, Method, String, ValidationContext)` | one method, before its attributes | `method #<n> «name» (argument types)` |
| `checkAttributes(AttributeSite, List<Attribute>, String, ValidationContext)` | one attribute table, before its attributes | address of the owner of the table |
| `checkAttribute(AttributeSite, int, Attribute, String, ValidationContext)` | one attribute, after `checkAttributes` of its table | `<owner> / attribute «name»` |
| `checkRecordComponent(RecordAttribute, int, RecordComponentInfo, String, ValidationContext)` | one component of a `Record` attribute | `<attribute> / component[<i>] «name»` |
| `checkRequires`, `checkExports`, `checkOpens`, `checkProvides` (each `(ModuleAttribute, int, <row>, String, ValidationContext)`) | one row of the `requires`, `exports`, `opens` or `provides` table of a `Module` attribute | `<attribute> / requires[<i>]` and its likes |
| `checkInnerClass(InnerClassesAttribute, int, InnerClass, String, ValidationContext)` | one row of `classes` | `attribute «InnerClasses» / classes[<i>]` |
| `checkBootstrapMethod(BootstrapMethodsAttribute, int, BootstrapMethod, String, ValidationContext)` | one row of `bootstrap_methods` | `<attribute> / bootstrap_methods[<i>]` |
| `checkOperation(CodeAttribute, int, Operation, String, ValidationContext)` | one decoded instruction of a `Code` attribute | `<attribute> / code[<offset>]` |

- The attribute tables are the five of `AttributeSite`: the class file, a field, a method, a
  `Code` attribute and a record component. Only the instructions a `code[]` array the model could
  decode yields are visited.
- Two things a hook must never do: throw, and trust the model. An index of the model is a `u2` in a
  `short` and may lead nowhere in a malformed file, so a rule reads it through the context; an item
  it cannot resolve it skips — the validity of the indexes is a rule of its own (`S-06`). A rule
  that throws is reported as a failure of the validator (`V-INT`), not as a violation of the file,
  and the walk goes on.
- `ConstantKinds.of(ConstantPoolItem)` is a package-private helper of the `rule` package that spells
  the kind of a pool entry the way table 4.4-A does (`"CONSTANT_Methodref_info"`), for the messages
  of the rules that report what kind of entry an index addresses.

## Implementation Notes

The hooks are called once per rule per item; the walk iterates the rule list in the order the
validator was given it, so the order of the violations of one item follows the order of that list.
`ClassFileWalker` skips a `null` element of any list of the model and treats a missing list as
empty, so a hook never sees a `null` item even though `ValidationContext` accessors accept `null`
arguments where they document it. A rule is added to the library by adding its class to the private
`defaultRules()` list of `RuleBasedClassFileValidator`, or to one instance by handing it to a
constructor. The rules of the library live in `annotate4j.classfile.validation.rule`; see
[Version Rules](./04-version-rules.md) and [Structural Rules](./05-structural-rules.md) for what
each of them checks.

## Related Documentation

### Technical Details
- [Rule Engine and Walk Design](../../design/classfile-validation/01-rule-engine-and-walk.md) - the dispatch, the item order and the failure guards
### Source Files
- src/main/java/annotate4j/classfile/validation/ValidationRule.java - the interface and its fourteen hooks
- src/main/java/annotate4j/classfile/validation/AttributeSite.java - the tables the attribute hooks are called for
- src/main/java/annotate4j/classfile/validation/rule/ConstantKinds.java - the names of the constant kinds used in rule messages
### Related Functions
- [Validator Framework](./01-validator-framework.md) - how rules are registered and run
- [Violations and Validation Context](./02-violations-and-validation-context.md) - what a hook is handed and how it reports
