# Class File Operations Design

Design notes for the instruction model in `src/main/java/annotate4j/classfile/structure/operation`:
how a raw opcode becomes a typed instruction object, how the decoded operands are declared, and how
the state of a single `code[]` decode is carried by the `OperationList` instead of by static fields.

## Documents

- [Instruction Model Architecture](./classfile-operations/01-instruction-model-architecture.md) - opcode dispatch, `@FieldOrder` decoding, offset/length metadata and switch padding
