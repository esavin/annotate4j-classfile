# Instruction Representation Check Function

## Description

`InstructionCheck` is the check `ImageSweep --ops` runs after a class file has been read: every
`Code` attribute of the class file — of the class itself, of a field, of a method, or nested in
the attribute list of another attribute, the attributes of the record components of a `Record`
attribute included — is examined for a list of instructions that is missing, cannot be printed,
or does not agree with the raw `code[]` walked by `InstructionWalker`.

The check is a measurement: it never throws on a class file, everything an instruction or the
walk of the model raises is caught and counted apart from `OutOfMemoryError`.

## Key Features

- `void examine(ClassFile classFile, String file)` — examines one class file that was read;
  `file` names it in the examples. A failure of the check itself on that class file is counted
  as an internal error, not as a problem of the class file.
- The three problems it reports:
  - (a) `getOperationList()` is `null` or its `getOperations()` is `null` — the model could not
    decode the `code[]` at all; the kind is the constant
    `getOperationList() == null`;
  - (b) `toString()` of an instruction throws — counted as `toString() exceptions (b)`, the kind
    being the exception's simple name together with the instruction class;
  - (c) the number of instructions in the list of the model differs from the number that
    `InstructionWalker.walk` finds in the raw `code[]` — counted as `count mismatches (c)`, the
    kind being `model more instructions than the walker` or `model fewer instructions than the
    walker`.
- The walk is always made, on `codeAttribute.getCode()` or on an empty array when it is `null`;
  an array the walker cannot decode is counted on its own (`arrays the walker could not decode`)
  with the walker's problem text as the kind, and the count comparison is skipped for it.
- `int problemAttributes()` — the number of `Code` attributes with at least one problem of any
  kind; `int internalErrors()` — the number of class files the check could not walk at all.
- `void report(PrintStream out)` — prints the section starting with
  `--- instruction representation (--ops)`, the counts, and one sub-section per problem kind.

## Related Documentation

### Technical Details
- [Round-Trip Sweep Design](../../design/classfile-handlers/01-round-trip-sweep.md) - design overview

### Source Files
- src/main/java/annotate4j/classfile/handler/InstructionCheck.java - the check and its report
- src/main/java/annotate4j/classfile/utils/InstructionWalker.java - `walk(byte[])` and its `Walk`
  result, the walk the model's list is compared with
- src/main/java/annotate4j/classfile/structure/attribute/CodeAttribute.java - the `Code`
  attribute the check reads

### Related Functions
- [Round-Trip Sweep](./01-image-sweep.md) - the tool that turns the check on with `--ops`
- [Problem Kinds and Failure Reports](./03-problem-kinds-and-reports.md) - the class that counts and prints the examples of each kind

## Implementation Notes

The attribute lists are walked recursively: a `CodeAttribute` is checked and then its own
attribute list is walked again, a `RecordAttribute` hands over the attribute lists of its
`RecordComponentInfo` components, and any other attribute implementing `HasAttributeList` is
followed into its attribute list. The location string built for the examples is the file name,
the class name resolved from the constant pool (`this_class`), then `.fieldName` or
`.nameDescriptor` for members, and `/ attribute <name>` or `/ record component <name>` for what
is nested.

The counts printed by `report` are `Code attributes examined`, `operation list null (a)`,
`toString() exceptions (b) <n> instructions`, `count mismatches (c) <n> of <lists> lists compared
with the walker`, `arrays the walker could not decode` and `Code attributes with problems`; a
sub-section with no problem prints its title followed by `: none`, and the internal errors are
printed as a section of their own. The examples per kind come from `ProblemKinds`.
