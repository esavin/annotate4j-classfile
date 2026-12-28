# Constant Pool Instructions Function

## Description

The instructions whose operand is an index into the constant pool of the class file: constant
loading, field and method access, type checks and object/array creation. They all store the index in
a `short index` field (a `byte index` for `ldc`) and use the helpers of `Operation` to turn that index
into something readable — either the pool entry itself or the resolved class name and member
signature. This is the cluster a caller uses when it needs to know *what* an instruction refers to,
not just its opcode.

## Key Features

- **Constant loading.** `LdcOperation` (`byte index`, `toString()` prints the referenced pool entry),
  `LdcWOperation` and `Ldc2WOperation` (`short index`; the index is rendered as `(index & 0xFFFF)`).
- **Static and instance field access.** `GetstaticOperation`, `PutstaticOperation`,
  `GetfieldOperation`, `PutfieldOperation` (`short index`).
- **Method invocation.** `InvokevirtualOperation`, `InvokespecialOperation`, `InvokestaticOperation`,
  `InvokeinterfaceOperation` (`short index`, plus `byte count` and `byte zerro` for the interface
  form) and `InvokeDynamicOperation` (`short index`, `short reserved`).
- **Type and object creation.** `NewOperation`, `AnewarrayOperation`, `CheckcastOperation`,
  `InstanceofOperation`, `MultianewarrayOperation` (`short index`, plus `byte dimensions` for the
  multi-dimensional form) and `NewarrayOperation` (an `atype` byte, no pool index).
- **Resolution helpers on the base class.** `getConstantPoolEntry(short index)` returns the
  `ConstantPoolItem` at the masked index, `getClassName(short index)` turns a `ClassInfo` entry into a
  dotted class name, and `getCommonSignature(short index)` turns a `CommonRefInfo` entry into
  `"<name> <descriptor>"`.
- **Rendered disassembly.** Invocation and field instructions append the resolved class and member to
  `super.toString()`; `NewOperation.toString()` renders it as `new <class>()`.

## Related Documentation

### Technical Details
- [Instruction Model Architecture](../../design/classfile-operations/01-instruction-model-architecture.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/operation/Operation.java` - `getConstantPoolEntry`, `getClassName`, `getCommonSignature`
- `src/main/java/annotate4j/classfile/structure/operation/LdcOperation.java`, `LdcWOperation.java`, `Ldc2WOperation.java` - constant loading
- `src/main/java/annotate4j/classfile/structure/operation/GetstaticOperation.java`, `PutstaticOperation.java`, `GetfieldOperation.java`, `PutfieldOperation.java` - field access
- `src/main/java/annotate4j/classfile/structure/operation/InvokevirtualOperation.java`, `InvokespecialOperation.java`, `InvokestaticOperation.java`, `InvokeinterfaceOperation.java`, `InvokeDynamicOperation.java` - invocation
- `src/main/java/annotate4j/classfile/structure/operation/NewOperation.java`, `AnewarrayOperation.java`, `CheckcastOperation.java`, `InstanceofOperation.java`, `MultianewarrayOperation.java` - object and array creation, type checks

### Related Functions
- [The Instruction Model](./01-operation-model.md) - the pool helpers these instructions call
- [Fixed-Format Instructions](./03-fixed-format-instructions.md) - the instructions with plain numeric operands

## Implementation Notes

A pool index operand is an unsigned 15/16-bit value stored in a signed `byte`/`short`, so every use
masks it (`& 0xFF`, `& 0xFFFF`); the source carries the note "the index is a u2 operand stored in a
signed short: from 32768 on it is negative" in `LdcWOperation`, `PutfieldOperation`,
`PutstaticOperation`, `CheckcastOperation`, `InstanceofOperation`, `AnewarrayOperation` and
`MultianewarrayOperation`.

Rendering differs by class: `InvokevirtualOperation`, `InvokestaticOperation` and
`InvokeinterfaceOperation` print the class name plus the signature, `InvokespecialOperation` prints
`": " + getCommonSignature(index)`, `GetfieldOperation` prints a `/* class:  <name> */` comment
before the signature, while `GetstaticOperation` prints `getConstantPoolEntry(index).toString()` and
`PutfieldOperation` / `PutstaticOperation` / `CheckcastOperation` / `InstanceofOperation` /
`LdcWOperation` print the masked index. `InvokeDynamicOperation.toString()` renders
`" invokedynamic #" + (0x0FFFF & (int) index) + ";"` and carries `@Since(major = 51)`.

These renderers need the constant pool: `CodeAttribute.setCode` sets it on every instruction of the
list, so `toString()` on an instruction built by a plain `new` (no pool) fails.
