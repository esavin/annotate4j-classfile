# Class File Utilities

The `annotate4j.classfile.utils` package holds the helpers that support reading, checking and
rewriting the texts of a class file without touching the model classes themselves. Four areas
live here: the modified UTF-8 codec for `CONSTANT_Utf8_info` bytes (`ModifiedUtf8`); the
grammar-driven readers that list and rename the class names of a descriptor or a signature
(`Descriptors`, `Signatures`); the bytecode walker and opcode name table that decode a `code[]`
array from the length table of the specification alone (`InstructionWalker`, `OpcodeMap`); and
the plain lookup and type-rendering helpers (`ConstantPoolUtils`, `TypeDecoder`,
`TypeListIterator`) that resolve a pool index to text and turn a descriptor fragment into the
Java type name it denotes.

## Documents

- [Modified UTF-8 Codec](./classfile-utils/01-modified-utf8.md) - `decode`, `byteLength` and `encode` for the bytes of a `CONSTANT_Utf8_info` structure
- [Descriptors and Signatures](./classfile-utils/02-descriptors-and-signatures.md) - `classNames` and `rewrite` over the descriptor grammar and the signature grammar
- [Instruction Walking and Opcode Names](./classfile-utils/03-instruction-walker-and-opcodes.md) - `InstructionWalker.walk` with its `Walk` result and the `OpcodeMap` mnemonic table
- [Constant Pool and Type Helpers](./classfile-utils/04-constant-pool-and-type-helpers.md) - `ConstantPoolUtils` index lookups, `TypeDecoder.decodeType` and `TypeListIterator`

## Design

- [Grammar Readers Design](../design/classfile-utils/01-grammar-readers.md) - the reading model and rename contract shared by `Descriptors` and `Signatures`
- [Design index](../design/classfile-utils.md)
