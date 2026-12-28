# Switch, Wide and Reserved Instructions Function

## Description

The instructions whose length is not fixed by the opcode alone. `tableswitch` and `lookupswitch` carry
0 to 3 padding bytes before their operands and a trailing array whose size comes from operands already
read; `wide` prefixes another instruction and changes the width of its index. Together with the three
reserved single-byte opcodes, these are the classes that need state from the decode rather than just
the byte stream in front of them.

## Key Features

- **`tableswitch`.** `TableswitchOperation` declares, in field order, `paddingBytes`
  (`@ContainerSize(fieldName = "padding")`), `defaultValue`, `lowValue`, `highValue` and
  `jumpOffsets` (`@ContainerSize(fieldName = "jumpOffsetsCount")`). `getJumpOffsetsCount()` returns
  `highValue - lowValue + 1`.
- **`lookupswitch`.** `LookupswitchOperation` declares `paddingBytes`
  (`@ContainerSize(fieldName = "padding")`), `defaultValue`, `npairsCount` and `matchOffsets`
  (`@ContainerSize(fieldName = "matchOffsetsCount")`). `getMatchOffsetsCount()` returns
  `npairsCount * 2`.
- **Padding from the decode offset.** Both switches compute the padding size as
  `(4 - (getOpcodeOffset() + 1) % 4) % 4`, i.e. 0 to 3 bytes so that the default value starts at a
  multiple of 4 from the start of `code[]`.
- **`wide`.** `WideOperation` reads `innerOpcode` (field order 2) and then dispatches a second time:
  `getInheritor()` returns `WideFormat1Operation` for the loads (21–25), the stores (54–58) and `ret`
  (169), `WideFormat2Operation` for `iinc` (132), and otherwise throws `InheritorNotFoundException`
  with `"inner opcode: " + innerOpcode`.
- **`wide` formats.** `WideFormat1Operation` adds `short indexValue`; `WideFormat2Operation` adds
  `short indexValue` and `short constValue`.
- **Reserved opcodes.** `BreakpointOperation` (202), `Impdep1Operation` (254) and `Impdep2Operation`
  (255) have no operands and are one byte long; they are registered in the opcode map like any other
  instruction.

## Related Documentation

### Technical Details
- [Instruction Model Architecture](../../design/classfile-operations/01-instruction-model-architecture.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/operation/TableswitchOperation.java` - `tableswitch` operands and padding
- `src/main/java/annotate4j/classfile/structure/operation/LookupswitchOperation.java` - `lookupswitch` operands and padding
- `src/main/java/annotate4j/classfile/structure/operation/WideOperation.java` - `wide` and its nested dispatch
- `src/main/java/annotate4j/classfile/structure/operation/WideFormat1Operation.java` - `wide` with one index
- `src/main/java/annotate4j/classfile/structure/operation/WideFormat2Operation.java` - `wide iinc` with index and constant
- `src/main/java/annotate4j/classfile/structure/operation/BreakpointOperation.java`, `Impdep1Operation.java`, `Impdep2Operation.java` - the reserved opcodes

### Related Functions
- [Instruction List Decoding](./02-instruction-list-decoding.md) - the `OperationList` state the switches read while they are being read
- [The Instruction Model](./01-operation-model.md) - `getOpcodeOffset()`, which carries the padding input

## Implementation Notes

`getPadding()` on both switches reads `getOpcodeOffset()`, which during the read resolves to
`OperationList.getCurrentOpcodeOffset()` — the instruction is not in the list yet, so it cannot use a
stored offset. `OperationListLoader.readContainerEntry` publishes that offset before each read and
stores the offset and the length on the instruction afterwards.

`WideOperation` re-implements `HasInheritor<Operation>` on top of the base class implementation, so
the switch on `innerOpcode` happens after field order 2 has been read; `getInheritors()` on it returns
the two format classes only. The padding fields of the switches are exposed as
`getPaddingBytes()` / `setPaddingBytes(byte[])` and their offsets as `int[]`
(`getJumpOffsets()`, `getMatchOffsets()`).
