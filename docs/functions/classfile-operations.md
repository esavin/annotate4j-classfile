# Class File Operations

The `annotate4j.classfile.structure.operation` module is the JVM bytecode instruction model of
annotate4j-classfile. It contains one class per decodable opcode of the `code[]` array of a `Code`
attribute — from `NopOperation` through `WideFormat2Operation` — all derived from the common base
class `Operation`. `Operation` maps a raw opcode byte to the class that knows the operands of that
instruction (`HasInheritor<Operation>`), exposes the decoded operand fields (declared with
`@FieldOrder`), renders a disassembly line (`getMnemonic()`, `toString()`) and resolves constant
pool operands through the variable pool of the class file. `OperationList` is the ordered list of
instructions decoded from a `code[]` array; it carries the state of that decode (the offset of the
instruction currently being read) so that variable-length instructions — `tableswitch`,
`lookupswitch`, `wide` — can compute the padding and the trailing operands they need. The module is
a derived representation: the raw `code[]` bytes stay authoritative, and the instruction objects are
built from them by `annotate4j.classfile.loader.OperationListLoader`.

## Documents

- [The Instruction Model](./classfile-operations/01-operation-model.md) - the `Operation` base class: opcode-to-class dispatch, decoded operands, mnemonics and disassembly text, constant pool resolution
- [Instruction List Decoding](./classfile-operations/02-instruction-list-decoding.md) - `OperationList`, instruction offsets and lengths, and the state a decode needs
- [Fixed-Format Instructions](./classfile-operations/03-fixed-format-instructions.md) - the no-operand, single-operand and branch instruction families
- [Constant Pool Instructions](./classfile-operations/04-constant-pool-instructions.md) - instructions whose operand addresses the constant pool, and their disassembly text
- [Switch, Wide and Reserved Instructions](./classfile-operations/05-switch-wide-and-reserved-instructions.md) - `tableswitch`, `lookupswitch`, `wide` and the reserved opcodes

## Design

- [Instruction Model Architecture](../design/classfile-operations/01-instruction-model-architecture.md) - opcode dispatch, decoded operands, offsets and switch padding
- [Design index](../design/classfile-operations.md)
