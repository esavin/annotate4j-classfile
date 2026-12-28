# Instruction and Opcode Tests Function

## Description
These tests check the decoded instruction representation of a `Code` attribute against the
opcode definitions of JVMS §6.5: the mnemonic of every opcode, the total length of every
instruction, the four-byte alignment of `tableswitch` and `lookupswitch` operands, the
state a decode carries while the loader is cloned, and the absence of shared state between
two concurrent decodes. `InstructionWalker` is an independent walker — it shares no code
with the model — that the tests use as their oracle.

## Key Features
- **Opcode names** (`OpcodeNameTest`) — for every opcode of the dispatch table of
  `Operation`, an instruction loaded by the real `OperationListLoader` must report the
  mnemonic that `OpcodeMap.get(byte)` gives the opcode, and `OpcodeMap` must have a name
  for each of them.
- **Instruction lengths** (`OperationLengthTest`) — through the real loader, the length
  recorded for every opcode equals the JVMS §6.5 length and every instruction starts where
  the previous one ended. The data provider builds a synthetic `code[]` per opcode, both
  switch kinds in each of their four alignments, and `wide` in both formats
  (`WIDE_INNER_OPCODES` selects format 1 for the loads, stores and `ret`, format 2 for
  `iinc`).
- **Switch alignment** (`SwitchAlignmentTest`) — the padding that follows a `tableswitch`
  or `lookupswitch` opcode depends on the sum of the lengths of the instructions before it;
  six `code[]` layouts are decoded through the `Code` attribute, and a switch must still
  report its own padding after other arrays have been decoded.
- **Loader state under cloning** (`OperationListLoaderTest`) — core clones the loader before
  reading a nested structure; the decode state lives in the root `OperationList`, so a
  `CloningLoader` that returns `(OperationListLoader) super.clone()` reads the list with
  the state of the root list.
- **Concurrent decodes** (`OperationListConcurrencyTest`) — two loads started together on
  a `CyclicBarrier` over an `ExecutorService` may not move each other's instruction
  position, so a switch padding in one load is never computed from the position of another.
- **Independent walker** (`InstructionWalker`, package-private) — `fixedLength(int)` gives
  the JVMS §6.5 length of a fixed-size instruction and `-1` for the variable-length and
  undefined opcodes; the walk reports `Instruction(int opcode, int innerOpcode, int offset,
  int length)` records. The `recorded` methods only adapt what the model recorded to the
  shape of the walk.
- **Walker tables** (`utils/InstructionWalkerTest`) — one sequence per opcode, including the
  reserved ones, checked against the `LENGTH_TABLE` transcribed from §6.5, plus the arrays
  the walker must report as undecodable instead of decoding them wrongly.
- **Walker on compiled bytecode** (`utils/InstructionWalkerCompiledCodeTest`) — a class
  with every kind of control flow javac offers is compiled at run time; every `code[]` of it
  must decode to its last byte and every branch and switch target must land on a boundary
  the walk reports.

## Related Documentation
### Technical Details
- [Test Suite Architecture Design](../../design/test-suite/01-test-suite-architecture.md) - the shared walker and the test layout
### Source Files
- src/test/java/annotate4j/classfile/tests/OpcodeNameTest.java - mnemonics of the dispatch table
- src/test/java/annotate4j/classfile/tests/OperationLengthTest.java - lengths and positions of every opcode
- src/test/java/annotate4j/classfile/tests/SwitchAlignmentTest.java - switch padding after other arrays
- src/test/java/annotate4j/classfile/tests/OperationListLoaderTest.java - decode state of a cloned loader
- src/test/java/annotate4j/classfile/tests/OperationListConcurrencyTest.java - two concurrent decodes
- src/test/java/annotate4j/classfile/tests/InstructionWalker.java - the independent instruction walk
- src/test/java/annotate4j/classfile/utils/InstructionWalkerTest.java - the walker against the §6.5 length table
- src/test/java/annotate4j/classfile/utils/InstructionWalkerCompiledCodeTest.java - the walker on compiled control flow
### Related Functions
- [Class File Structure and Loader Regression Tests](./03-structure-and-loader-regressions.md) - `CodeAttributeErrorTest` and `UnsignedPoolIndexTest`
- [Instruction List Decoding](../classfile-operations/02-instruction-list-decoding.md) - the decoding these tests exercise
- [Switch, Wide and Reserved Instructions](../classfile-operations/05-switch-wide-and-reserved-instructions.md) - the instruction classes under test
- [Instruction Walker and Opcodes](../classfile-utils/03-instruction-walker-and-opcodes.md) - the utility `InstructionWalker` tests refer to

## Implementation Notes
Both `OpcodeNameTest` and `OperationLengthTest` reflect on the dispatch table of `Operation`
with `getDeclaredField` to enumerate the opcodes, so a new opcode is covered without editing
the test. `OperationLengthTest` and `InstructionWalkerTest` decide whether an opcode is
defined by the same rule the walker states: `opcode >= 0 && opcode <= 202 || opcode == 254
|| opcode == 255`, with `tableswitch`, `lookupswitch` and `wide` treated as variable.
