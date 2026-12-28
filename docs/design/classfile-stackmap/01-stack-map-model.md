# Stack Map Model Design

## Overview

The package holds two small class hierarchies and nothing else. `StackMapFrame` is the base of the
seven frame shapes of a `StackMapTable` entry list; `VerificationTypeInfo` is the base of the nine
item kinds a frame can hold. Each base class reads exactly one leading byte — `frameType` for a
frame, `tag` for an item — and answers `getInheritor()` with the subclass that knows the rest of
the structure. All byte layout after that byte is expressed with the annotated field model
(`@FieldOrder`, `@ContainerSize`), so the classes contain no reader code of their own: only
dispatch logic, derived-value overrides and plain accessors.

## Architecture / Components

### `StackMapFrame` — the frame header and range dispatch

**File:** `src/main/java/annotate4j/classfile/structure/stackmapframe/StackMapFrame.java`
**Purpose:** reads the `frameType` byte and selects the concrete frame class from its numeric
range; also defines the polymorphic `getOffsetDelta()` contract.
**API / Interface:**

```java
public class StackMapFrame implements HasInheritor<StackMapFrame> {

    private static final Map<String, Class<? extends StackMapFrame>> m = new HashMap<String, Class<? extends StackMapFrame>>();

    @FieldOrder(index = 1)
    private byte frameType;

    public short getOffsetDelta() {
        return 0;
    }

    @Override
    public Class<? extends StackMapFrame> getInheritor() throws InheritorNotFoundException { … }
}
```

The static table maps names to classes (`"SAME"` → `SameFrame`, `"SAME_LOCALS_1_STACK_ITEM"` →
`SameLocals1StackItem`, `"SAME_LOCALS_1_STACK_ITEM_EXTENDED"` → `SameLocals1StackItemExtended`,
`"CHOP"` → `ChopFrame`, `"SAME_FRAME_EXTENDED"` → `SameFrameExtended`, `"APPEND"` → `AppendFrame`,
`"FULL_FRAME"` → `FullFrame`); `getInheritor()` computes the name from the byte ranges and returns
the mapped class, throwing `InheritorNotFoundException` when no range matched.

### The frame shapes

**Files:** `src/main/java/annotate4j/classfile/structure/stackmapframe/SameFrame.java`,
`SameLocals1StackItem.java`, `SameLocals1StackItemExtended.java`, `ChopFrame.java`,
`SameFrameExtended.java`, `AppendFrame.java`, `FullFrame.java`
**Purpose:** each class declares only the fields its frame kind has, continuing the field order at
index 2, and overrides `getOffsetDelta()` accordingly.
**API / Interface:**

```java
public class AppendFrame extends StackMapFrame {

    @FieldOrder(index = 2)
    private short offsetDelta;

    @FieldOrder(index = 3)
    @ContainerSize(fieldName = "frameType", corrector = -251)
    private List<VerificationTypeInfo> locals;
    …
}
```

```java
public class SameLocals1StackItem extends StackMapFrame {

    @FieldOrder(index = 2)
    private VerificationTypeInfo stackItem;

    public short getOffsetDelta() {
        return (short) (getFrameType() - 64);
    }
    …
}
```

### `VerificationTypeInfo` — the item header and tag dispatch

**File:** `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/VerificationTypeInfo.java`
**Purpose:** reads the `tag` byte and switches to the item class that describes the slot.
**API / Interface:**

```java
public class VerificationTypeInfo implements HasInheritor<VerificationTypeInfo> {

    private static final Map<String, Class<? extends VerificationTypeInfo>> m = new HashMap<String, Class<? extends VerificationTypeInfo>>();

    @FieldOrder(index = 1)
    private byte tag;

    @Override
    public Class<? extends VerificationTypeInfo> getInheritor() throws InheritorNotFoundException { … }
}
```

### The item classes

**Files:** `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemTop.java`,
`ItemInteger.java`, `ItemFloat.java`, `ItemDouble.java`, `ItemLong.java`, `ItemNull.java`,
`ItemUninitializedThis.java`, `ItemObject.java`, `ItemUninitialized.java`
**Purpose:** seven empty marker subclasses (the tag byte is the whole item) plus the two that add a
second field.
**API / Interface:**

```java
public class ItemObject extends VerificationTypeInfo {

    @FieldOrder(index = 2)
    private short constantPoolIndex;
    …
}
```

```java
public class ItemUninitialized extends VerificationTypeInfo {

    @FieldOrder(index = 2)
    private short offset;
    …
}
```

## Design Decisions

- **One leading byte decides the class.** Both hierarchies implement `HasInheritor`, so the generic
  reader chooses the subclass before reading any further bytes; subclasses therefore number their
  first own field at `@FieldOrder(index = 2)`, and the base class owns index 1. Adding a frame or
  item kind means adding one class plus one table entry (and, for frames, one range test).
- **Range dispatch for frames, exact dispatch for items.** `frameType` encodes the frame kind in a
  numeric range and, for the compact forms, encodes the offset delta as well, so `getInheritor()`
  compares against ranges; `tag` is an enumeration, so `getInheritor()` switches on exact values.
  Values outside the defined sets are errors: `InheritorNotFoundException` carries the class name
  and the offending byte as a string.
- **The offset delta is a polymorphic accessor, not always a field.** `StackMapFrame.getOffsetDelta()`
  returns `0`; `SameFrame` returns `getFrameType()`; `SameLocals1StackItem` returns
  `(short) (getFrameType() - 64)`; the extended shapes return their `offsetDelta` field. Callers
  never need to know which storage a frame used.
- **A count can come from a corrected field.** The `APPEND` frame has no count field in the class
  file, so `AppendFrame.locals` is sized with
  `@ContainerSize(fieldName = "frameType", corrector = -251)` — the container size is the
  `frameType` byte adjusted by `-251`, giving one, two or three locals for frame types 252, 253
  and 254. `FullFrame` instead uses the explicit `localsCount` and `stackItemsCount` fields.
- **Raw indices, no resolution.** `ItemObject.constantPoolIndex` and `ItemUninitialized.offset`
  stay `short` numbers, and the package holds no reference to the class file or the constant pool;
  resolving a `CONSTANT_Class_info` behind an `ITEM_Object` is the caller's task.
- **Marker subclasses exist to be named.** The seven data-less item classes add no behaviour, but
  the dispatch must return a class, so each kind gets a type a caller can `instanceof` against
  instead of inspecting the raw tag.

## Source Files

- `src/main/java/annotate4j/classfile/structure/stackmapframe/StackMapFrame.java` - base frame, `frameType`, range table and dispatch
- `src/main/java/annotate4j/classfile/structure/stackmapframe/SameFrame.java` - `SAME`, delta taken from the type byte
- `src/main/java/annotate4j/classfile/structure/stackmapframe/SameLocals1StackItem.java` - `SAME_LOCALS_1_STACK_ITEM` with one stack item
- `src/main/java/annotate4j/classfile/structure/stackmapframe/SameLocals1StackItemExtended.java` - the same with an explicit `offsetDelta`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/ChopFrame.java` - `CHOP` with `offsetDelta`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/SameFrameExtended.java` - `SAME_FRAME_EXTENDED` with `offsetDelta`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/AppendFrame.java` - `APPEND` with locals sized from `frameType`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/FullFrame.java` - `FULL_FRAME` with explicit locals and stack counts
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/VerificationTypeInfo.java` - base item, `tag`, switch dispatch
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/` - the nine `Item*` classes
- `src/main/java/annotate4j/classfile/structure/attribute/StackMapTable.java` - the attribute that holds `List<StackMapFrame> stackMapFrameList` and triggers this package

## Related Documentation

- [classfile-stackmap Functions](../../functions/classfile-stackmap.md) - what the module does from the user's side
- [classfile-stackmap Design Index](../classfile-stackmap.md) - the design index of the module
