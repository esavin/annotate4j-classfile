# Instruction Model Architecture Design

## Overview

Every decodable JVM instruction is a subclass of `Operation`. The base class owns three things:
the opcode byte, the mapping from that byte to the subclass that knows the instruction's operands,
and the metadata of the decode (offset and length in `code[]`). A subclass adds only the operand
fields it declares with `@FieldOrder` and its `getMnemonic()` / `toString()` rendering. `OperationList`
is the container that holds the decoded instructions and the state of the decode they came from.

## Architecture / Components

### `Operation` — base class and opcode registry

**File:** `src/main/java/annotate4j/classfile/structure/operation/Operation.java`
**Purpose:** opcode dispatch to the concrete instruction class, common accessors, constant pool
resolution helpers, decode metadata.
**API / Interface:**

```java
public class Operation implements HasInheritor<Operation> {

    @FieldOrder(index = 1)
    private byte opcode;

    @Override
    public Class<? extends Operation> getInheritor() throws InheritorNotFoundException {
        Class<? extends Operation> clazz = m.get(opcode);
        if (clazz == null) {
            throw new InheritorNotFoundException(this.getClass().getName(), String.valueOf(opcode));
        }
        return clazz;
    }
```

`m` is a `static Map<Byte, Class<? extends Operation>>` filled in a static initializer with every
opcode from 0 to 202 plus 254 and 255; values 203–253 are absent and therefore raise
`InheritorNotFoundException`. Several opcodes share one class — for example 3–8 all map to
`IconstNOperation`, 153–158 to `IfOperation`, 159–164 to `IfIcmpOperation` — and the concrete
subclass recovers the exact mnemonic from the stored opcode.

Constant pool operands are always `private` primitives in this model (a pool index operand is an
unsigned 15/16-bit value that does not fit a signed `byte`/`short`), so the base class offers the
masked lookups that every renderer uses:

```java
public ConstantPoolItem getConstantPoolEntry(short index) {
    return getConstantPoolList().get((index & 0xFFFF) - 1);
}

public String getCommonSignature(short index) { ... }   // "<name> <descriptor>"
public String getClassName(short index) { ... }         // class name, '/' replaced by '.'
```

The base rendering is `(0x0FF & (int) getOpcode()) + ": " + getMnemonic()`; subclasses append their
operands to `super.toString()`.

### `OperationList` — the instruction container and decode state

**File:** `src/main/java/annotate4j/classfile/structure/operation/OperationList.java`
**Purpose:** an ordered list of `Operation` objects decoded from a `code[]` array, plus the offset
of the instruction currently being read.
**API / Interface:**

```java
@FieldOrder(index = 1)
@ContainerSize(untilEof = true)
@Inject(fieldName = "code")
@Inject(fieldName = "operationList")
List<Operation> operations;

public OperationList getOperationList() {
    return this;
}

public int getCurrentOpcodeOffset() {
    return currentOpcodeOffset;
}
```

The three annotations describe how the generic binary loader fills the list: `@ContainerSize(untilEof = true)`
reads until the stream ends, and the two `@Inject` declarations hand every element the `code[]`
array and the list itself (through the `getOperationList()` getter above) before its operands are
read. The list is documented in its own Javadoc as a derived representation that does not take part
in reading and writing the class file.

### Decode metadata and switch padding

**File:** `src/main/java/annotate4j/classfile/structure/operation/Operation.java`
**Purpose:** expose the offset and the length of an instruction inside `code[]` and let a
variable-length instruction reach the offset published by the loader.

```java
public int getOpcodeOffset() {
    if (opcodeOffset >= 0 || operationList == null) {
        return opcodeOffset;
    }
    return operationList.getCurrentOpcodeOffset();
}
```

`getOpcodeLength()` returns the number of bytes the instruction occupied (opcode, padding and
operands), or `-1` when the instruction was not read from a `code[]` array. Both values are set by
`annotate4j.classfile.loader.OperationListLoader.readContainerEntry`, which publishes the current
stream position in the root list before the read and stores the offset and the length difference on
the instruction after it.

That published offset is what makes the alignment padding of the two switches computable while
they are being read — `paddingBytes` is sized by `@ContainerSize(fieldName = "padding")`:

```java
public int getPadding() {
    return (4 - (getOpcodeOffset() + 1) % 4) % 4;
}
```

`TableswitchOperation` and `LookupswitchOperation` both use this formula. Because the offset of the
instruction is not known before the stream has been positioned, the value comes from the list, not
from the instruction's own `opcodeOffset` field, which is still `-1` during the read.

### `WideOperation` — a two-level opcode dispatch

**File:** `src/main/java/annotate4j/classfile/structure/operation/WideOperation.java`
**Purpose:** a second dispatch step, because `wide` prefixes a whole family of other instructions.
**API / Interface:**

```java
@Override
public Class<? extends Operation> getInheritor() throws InheritorNotFoundException {
    if ((innerOpcode >= 21 && innerOpcode <= 25) || (innerOpcode >= 54 && innerOpcode <= 58) || innerOpcode == (byte) 169) {
        return WideFormat1Operation.class;
    } else if (innerOpcode == (byte) 132) {
        return WideFormat2Operation.class;
    } else {
        throw new InheritorNotFoundException(this.getClass().getName(), "inner opcode: " + innerOpcode);
    }
}
```

After `innerOpcode` has been read (field order 2), the loader switches to `WideFormat1Operation`
(one further two-byte index) or `WideFormat2Operation` (two-byte index and two-byte constant).

## Design Decisions

- **One class per operand shape, not per opcode.** Opcodes whose operand layout is identical share a
  class (`IconstNOperation`, `IloadNOperation`, `IfOperation`, ...) and derive the mnemonic
  arithmetically from `getOpcode()` (e.g. `"iload_" + (getOpcode() - 26)`). The opcode-to-class map
  is therefore the single table that lists what the model can decode.
- **Operands are declared, not parsed.** A subclass only declares fields with `@FieldOrder(index = n)`
  and optional `@ContainerSize`; the actual byte reading is done by the generic loader of the core
  library. Instructions with an operand count that depends on an earlier operand (`tableswitch`,
  `lookupswitch`) express that dependency as `@ContainerSize(fieldName = "...")` over a getter that
  computes the count (`getJumpOffsetsCount()`, `getMatchOffsetsCount()`).
- **The decode state lives in the list, so loads are independent.** `currentOpcodeOffset` is an
  instance field of `OperationList`, not a static, so two lists can be read at the same time; the
  operation reaches its own list through the injected `operationList` reference.
- **The model never decides the file format.** `OperationList` is derived from `code[]`; when the
  instruction list cannot be decoded, the raw bytes stay authoritative and the attribute records the
  failure — see `src/main/java/annotate4j/classfile/structure/attribute/CodeAttribute.java`.
- **Unsigned operands are masked at the use site.** Pool indices, branch offsets and the `u1`/`u2`
  operands are stored in signed primitives, so every consumer widens with `& 0xFF` / `& 0xFFFF`
  before using them as an index or printing them (`getConstantPoolEntry`, `LdcOperation.toString()`,
  `MultianewarrayOperation.toString()`, `AnewarrayOperation.toString()`).

## Source Files

- `src/main/java/annotate4j/classfile/structure/operation/Operation.java` - base class, opcode
  registry, constant pool helpers, offset/length metadata
- `src/main/java/annotate4j/classfile/structure/operation/OperationList.java` - instruction container
  and decode state
- `src/main/java/annotate4j/classfile/structure/operation/WideOperation.java` - nested dispatch of
  the `wide` prefix with `WideFormat1Operation.java` and `WideFormat2Operation.java`
- `src/main/java/annotate4j/classfile/structure/operation/TableswitchOperation.java` and
  `src/main/java/annotate4j/classfile/structure/operation/LookupswitchOperation.java` - padding
  computed from the published opcode offset
- `src/main/java/annotate4j/classfile/loader/OperationListLoader.java` - the loader that publishes
  the offset before and stores the offset and length after each instruction

## Related Documentation

- [classfile-operations Functions](../../functions/classfile-operations.md) - what the module does from the user's side
- [classfile-operations Design Index](../classfile-operations.md) - the design index of the module
