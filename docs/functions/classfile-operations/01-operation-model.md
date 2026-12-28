# The Instruction Model Function

## Description

`Operation` is the base class of every decoded JVM instruction and the entry point into the module.
A caller that holds an `Operation` sees three things: which instruction it is (the opcode byte and
the mnemonic), the operands that were read from the `code[]` array (class-specific getters), and a
readable disassembly line from `toString()`. Clients that walk a decoded method — the validation
rules, `annotate4j.classfile.utils.InstructionWalker` comparisons and the image rendering code —
work against this surface rather than against the concrete classes.

## Key Features

- **Opcode identity.** `getOpcode()` returns the byte read at field order 1; `getMnemonic()` returns
  the JVM mnemonic (`"nop"`, `"invokevirtual"`, `"tableswitch"`, ...). Opcodes that share a class
  derive their mnemonic from the opcode number, e.g. `IloadNOperation.getMnemonic()` returns
  `"iload_" + (getOpcode() - 26)`; grouped branches use a `switch` on `0x0FF & (int) getOpcode()`
  (`IfOperation`, `IfIcmpOperation`, `IfAcmpOperation`) and throw
  `RuntimeException("Wrong opcode for if operation: " + getOpcode())` for an unexpected value.
- **Disassembly text.** `Operation.toString()` returns `(0x0FF & (int) getOpcode()) + ": " + getMnemonic()`;
  subclasses append their operands, and the constant-pool-bearing instructions append the resolved
  member instead of a raw index.
- **Opcode-to-class dispatch.** `getInheritor()` (from `annotate4j.core.HasInheritor`) maps the opcode
  to the class that knows its operands; it throws `InheritorNotFoundException` for an opcode the
  model has no entry for. `getInheritors()` returns all mapped classes.
- **Constant pool access.** `getConstantPoolList()` / `setConstantPoolList(List<ConstantPoolItem>)`
  hold the pool of the class file; `getConstantPoolEntry(short index)` returns the entry for an
  operand index, `getClassName(short index)` resolves a `ClassInfo` entry to a dotted class name, and
  `getCommonSignature(short index)` resolves a `CommonRefInfo` entry to `"<name> <descriptor>"`.
  `annotate4j.classfile.structure.attribute.CodeAttribute.setCode` sets the pool on every instruction
  of the list.
- **Decode metadata.** `getOpcodeOffset()` is the offset of the instruction in `code[]` (`-1` when it
  was not read from one) and `getOpcodeLength()` is its byte length (`-1` likewise). While a load is
  in progress the offset is taken from the containing `OperationList`. See
  [Instruction List Decoding](./02-instruction-list-decoding.md).

## Related Documentation

### Technical Details
- [Instruction Model Architecture](../../design/classfile-operations/01-instruction-model-architecture.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/operation/Operation.java` - base class, opcode registry, pool helpers
- `src/main/java/annotate4j/classfile/structure/operation/OperationList.java` - the list an instruction belongs to
- `src/main/java/annotate4j/classfile/structure/operation/WideOperation.java` - nested dispatch for the `wide` prefix

### Related Functions
- [Instruction List Decoding](./02-instruction-list-decoding.md) - how instructions are produced from `code[]`
- [Fixed-Format Instructions](./03-fixed-format-instructions.md) - the concrete subclasses with fixed operands
- [Constant Pool Instructions](./04-constant-pool-instructions.md) - the subclasses that render pool entries
- [Switch, Wide and Reserved Instructions](./05-switch-wide-and-reserved-instructions.md) - the operand-driven subclasses

## Implementation Notes

The registry is the `static Map<Byte, Class<? extends Operation>> m` in `Operation`; it covers
opcodes 0 through 202 and the reserved opcodes 254 and 255, so values 203–253 have no class and raise
`InheritorNotFoundException`. A subclass is never selected by `instanceof`; dispatch always goes
through the opcode byte, which is what lets a single class serve several opcodes.

`Operation` also keeps legacy `Stack<Object> stack` accessors (`getStack()` / `setStack(Stack<Object>)`)
and a `byte[] code` field that the `OperationList` injects into every element
(`@Inject(fieldName = "code")`). No subclass in this module reads either of them.
