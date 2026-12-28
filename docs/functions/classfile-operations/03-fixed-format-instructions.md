# Fixed-Format Instructions Function

## Description

The largest family of the module: the instructions whose operands have a fixed, opcode-determined
layout. Each subclass declares its operand fields with `@FieldOrder` so that the generic loader can
read them directly after the opcode, and renders them in `toString()`. They cover the no-operand
instructions, the one-byte and two-byte operands, the local-variable index operands, the arithmetic
and conversion families and the branch instructions.

## Key Features

- **No operands.** `NopOperation`, `AconstNullOperation`, `IconstM1Operation`, `IconstNOperation`,
  `LconstNOperation`, `FconstNOperation`, `DconstNOperation`, the `xaload` / `xastore` family
  (`IaloadOperation`, `AaloadOperation`, ... `SastoreOperation`), `PopOperation`, `Pop2Operation`,
  `DupOperation`, `DupX1Operation`, `DupX2Operation`, `Dup2Operation`, `Dup2X1Operation`,
  `Dup2X2Operation`, `SwapOperation`, the arithmetic and conversion classes (`IaddOperation` ...
  `LxorOperation`, `I2lOperation` ... `I2sOperation`), the comparisons (`LcmpOperation`,
  `FcmplOperation`, `FcmpgOperation`, `DcmplOperation`, `DcmpgOperation`), the returns
  (`IreturnOperation`, `LreturnOperation`, `FreturnOperation`, `DreturnOperation`,
  `AreturnOperation`, `ReturnOperation`), `ArraylengthOperation`, `AthrowOperation`,
  `MonitorenterOperation`, `MonitorexitOperation`. They add nothing beyond `getMnemonic()`.
- **One-byte operand.** `BipushOperation` (`byte b`), `LdcOperation` (`byte index`),
  `NewarrayOperation` (`byte atype`), `RetOperation` (`byte index`), and the load/store pair
  `AloadOperation` / `AstoreOperation` / `IloadOperation` / `IstoreOperation` / `LloadOperation` /
  `LstoreOperation` / `FloadOperation` / `FstoreOperation` / `DloadOperation` / `DstoreOperation`
  (`byte index`).
- **Two-byte operand.** `SipushOperation` (`short s`), `IincOperation` (`byte index`, `byte constant`),
  `GotoOperation` (`short address`), `JsrOperation` (`short address`), `IfnullOperation` and
  `IfnonnullOperation` (field named `index`), the conditional branches `IfOperation`, `IfIcmpOperation`,
  `IfAcmpOperation` (`public short address`).
- **Four-byte branch offset.** `GotoWOperation` (`int branchoffset`), `JsrWOperation` (`int offset`).
- **Derived mnemonics.** The four `_0`..`_3` forms share one class per type and compute the suffix
  from the opcode: `IconstNOperation`, `LconstNOperation`, `FconstNOperation`, `DconstNOperation`,
  `IloadNOperation`, `LloadNOperation`, `FloadNOperation`, `DloadNOperation`, `AloadNOperation`,
  `IstoreNOperation`, `LstoreNOperation`, `FstoreNOperation`, `DstoreNOperation`, `AstoreNOperation`.
- **Typed array creation.** `NewarrayOperation.getArrayType()` maps `atype` to the symbolic type name
  (`4` → `"T_BOOLEAN"`, `5` → `"T_CHAR"`, `6` → `"T_FLOAT"`, `7` → `"T_DOUBLE"`, `8` → `"T_BYTE"`,
  `9` → `"T_SHORT"`, `10` → `"T_INT"`, `11` → `"T_LONG"`) and throws
  `RuntimeException("wrong array type or not initialized: " + atype)` otherwise.

## Related Documentation

### Technical Details
- [Instruction Model Architecture](../../design/classfile-operations/01-instruction-model-architecture.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/operation/` - one subclass per operand shape, e.g.
  `BipushOperation.java`, `SipushOperation.java`, `IincOperation.java`, `IloadNOperation.java`,
  `IfOperation.java`, `IfIcmpOperation.java`, `IfAcmpOperation.java`, `GotoWOperation.java`,
  `JsrWOperation.java`, `NewarrayOperation.java`

### Related Functions
- [The Instruction Model](./01-operation-model.md) - the base class these extend
- [Constant Pool Instructions](./04-constant-pool-instructions.md) - the subclasses whose operand is a pool index
- [Switch, Wide and Reserved Instructions](./05-switch-wide-and-reserved-instructions.md) - the variable-length subclasses

## Implementation Notes

`IincOperation` declares `@FieldOrder(index = 2) private byte index` and
`@FieldOrder(index = 3) private byte constant`; `BipushOperation` and `SipushOperation` store their
immediate as a signed `byte`/`short` and print it as read. `NewarrayOperation.atype` and
`IfOperation.address` / `IfIcmpOperation.address` / `IfAcmpOperation.address` are `public` fields
with getters and setters.

The `x_0`..`x_3` mnemonic computation depends on the opcode being set, so it is only meaningful on
an instruction produced by a decode; an instance created with `new` and never given an opcode
prints a mnemonic derived from the default `0`.
