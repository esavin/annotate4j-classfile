# Instruction List Decoding Function

## Description

`OperationList` is the ordered list of instructions decoded from the `code[]` array of a `Code`
attribute. It is the object a caller iterates to see the body of a method, and it also carries the
state a decode needs while it runs. The list is a derived representation: it is built from `code[]`
by `annotate4j.classfile.loader.OperationListLoader` and takes no part in reading or writing the
class file itself, so a `code[]` array the model cannot decode leaves the class file intact.

## Key Features

- **Ordered instruction access.** `getOperations()` returns the `List<Operation>` in `code[]` order;
  each element carries its own offset and length (`getOpcodeOffset()`, `getOpcodeLength()`).
- **Read to end of stream.** The list field is declared with `@ContainerSize(untilEof = true)`, so
  the loader reads instructions until `code[]` is exhausted.
- **Injection of the array and the list.** `@Inject(fieldName = "code")` and
  `@Inject(fieldName = "operationList")` hand every element the raw bytes and the list itself
  (through the `getOperationList()` getter), so an instruction can reach the state of its own load.
- **Published opcode offset.** `getCurrentOpcodeOffset()` / `setCurrentOpcodeOffset(int)` hold the
  offset in `code[]` of the instruction being read right now, or `-1` while nothing is read. The
  loader sets it before each read; `tableswitch` and `lookupswitch` read the padding size from it.
- **Independent loads.** The state of a decode is the list plus the loader of that load, and nothing
  is static, so two lists can be read at the same time.
- **Raw bytes at hand.** `OperationList.getCode()` exposes the `code[]` array the list was created
  over (the constructor takes it: `public OperationList(byte[] code)`).

## Related Documentation

### Technical Details
- [Instruction Model Architecture](../../design/classfile-operations/01-instruction-model-architecture.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/operation/OperationList.java` - the list and its decode state
- `src/main/java/annotate4j/classfile/loader/OperationListLoader.java` - the loader that fills the list and stores offsets and lengths
- `src/main/java/annotate4j/classfile/structure/attribute/CodeAttribute.java` - creates the list from `code[]` and exposes it with `getOperationList()`

### Related Functions
- [The Instruction Model](./01-operation-model.md) - the elements of the list
- [Switch, Wide and Reserved Instructions](./05-switch-wide-and-reserved-instructions.md) - the instructions that depend on the published offset

## Implementation Notes

`Operation.getOpcodeOffset()` prefers the value stored on the instruction and falls back to
`operationList.getCurrentOpcodeOffset()` while the instruction is still being read — at that moment
the instruction is not yet in the list. `OperationListLoader.readContainerEntry` publishes the
stream position before the read and afterwards stores the offset and the length
(`streamPosition() - start`) on the instruction.

When the list cannot be decoded, `CodeAttribute` keeps `code[]` authoritative and exposes the
failure as `getOperationListError()`; `getOperationList()` is `null` in that case.
