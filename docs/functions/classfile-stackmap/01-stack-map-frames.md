# Stack Map Frames Function

## Description

The frame layer of the `StackMapTable` attribute: one `StackMapFrame` object per entry of
`StackMapTable.stackMapFrameList`. A frame begins with a single `frameType` byte, and that byte is
what selects the class that reads the rest of the frame — the compact `SAME` forms read nothing
more, the extended forms add an `offsetDelta`, `APPEND`/`FULL_FRAME` add `VerificationTypeInfo`
lists. Callers work with the `StackMapFrame` base type and ask each frame for its
`getOffsetDelta()` and, where the frame has them, its locals and stack items.

## Key Features

### Dispatch by `frameType` range (`StackMapFrame`)

- `frameType` is read first (`@FieldOrder(index = 1)`); the static map `m` holds the seven names
  and classes the dispatch can return: `"SAME"`, `"SAME_LOCALS_1_STACK_ITEM"`,
  `"SAME_LOCALS_1_STACK_ITEM_EXTENDED"`, `"CHOP"`, `"SAME_FRAME_EXTENDED"`, `"APPEND"`,
  `"FULL_FRAME"`.
- `getInheritor()` selects the name from the numeric value of `frameType`:

  | `frameType` | selected frame |
  |---|---|
  | `0`–`63` | `SAME` → `SameFrame` |
  | `64`–`127` | `SAME_LOCALS_1_STACK_ITEM` → `SameLocals1StackItem` |
  | `247` | `SAME_LOCALS_1_STACK_ITEM_EXTENDED` → `SameLocals1StackItemExtended` |
  | `248`–`250` | `CHOP` → `ChopFrame` |
  | `251` | `SAME_FRAME_EXTENDED` → `SameFrameExtended` |
  | `252`–`254` | `APPEND` → `AppendFrame` |
  | `255` | `FULL_FRAME` → `FullFrame` |

- Any other value leaves the name unset and `getInheritor()` throws
  `InheritorNotFoundException(this.getClass().getName(), String.valueOf(frameType))`.
- `getInheritors()` returns `m.values()`, the collection the validators walk.
- `getOffsetDelta()` is declared on the base class and returns `0` there; the concrete frames
  override it.

### The concrete frame shapes

- **`SameFrame`** — no fields beyond the inherited `frameType`; `getOffsetDelta()` returns
  `getFrameType()`, so the byte itself is the offset delta.
- **`SameLocals1StackItem`** — `stackItem` (`@FieldOrder(index = 2)`, type
  `VerificationTypeInfo`); `getOffsetDelta()` returns `(short) (getFrameType() - 64)`; accessors
  `getStackItem()` / `setStackItem(VerificationTypeInfo)`.
- **`SameLocals1StackItemExtended`** — `offsetDelta` (2), `stackItem` (3) of type
  `VerificationTypeInfo`; accessors `getOffsetDelta()`, `setOffsetDelta(short)`, `getStackItem()`,
  `setStackItem(VerificationTypeInfo)`.
- **`ChopFrame`** — `offsetDelta` (2) only.
- **`SameFrameExtended`** — `offsetDelta` (2) only; same shape as `ChopFrame`, selected instead by
  `frameType == 251`.
- **`AppendFrame`** — `offsetDelta` (2) and `List<VerificationTypeInfo> locals` (3) declared with
  `@ContainerSize(fieldName = "frameType", corrector = -251)`: the number of appended locals comes
  from the `frameType` byte itself (frame types 252–254 yield one to three entries), not from a
  separate count field. Accessors `getLocals()` / `setLocals(List<VerificationTypeInfo>)`.
- **`FullFrame`** — `offsetDelta` (2), `localsCount` (3) with `List<VerificationTypeInfo> locals`
  (4) sized by `@ContainerSize(fieldName = "localsCount")`, and `stackItemsCount` (5) with
  `List<VerificationTypeInfo> stack` (6) sized by `@ContainerSize(fieldName = "stackItemsCount")`;
  accessors `getOffsetDelta()`, `getLocalsCount()`, `getLocals()`, `getStackItemsCount()`,
  `getStack()` and their setters.

## Related Documentation

### Technical Details
- [Stack Map Model Design](../../design/classfile-stackmap/01-stack-map-model.md) - design overview
- [Verification Type Information](./02-verification-type-info.md) - the `VerificationTypeInfo` objects a frame holds

### Source Files
- `src/main/java/annotate4j/classfile/structure/stackmapframe/StackMapFrame.java` - base frame, `frameType`, range dispatch
- `src/main/java/annotate4j/classfile/structure/stackmapframe/SameFrame.java` - the compact `SAME` frame
- `src/main/java/annotate4j/classfile/structure/stackmapframe/SameLocals1StackItem.java` - `SAME_LOCALS_1_STACK_ITEM`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/SameLocals1StackItemExtended.java` - `SAME_LOCALS_1_STACK_ITEM_EXTENDED`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/ChopFrame.java` - `CHOP`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/SameFrameExtended.java` - `SAME_FRAME_EXTENDED`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/AppendFrame.java` - `APPEND`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/FullFrame.java` - `FULL_FRAME`

### Related Functions
- [Bootstrap Method and Stack Map Attributes](../classfile-attributes/07-bootstrap-and-stackmap.md) - the `StackMapTable` attribute that holds the frame list

## Implementation Notes

`StackMapFrame` implements `HasInheritor<StackMapFrame>` from `annotate4j.core`, which is the hook
the generic field-order reader uses to replace the base instance with the selected subclass; the
subclasses therefore start their own `@FieldOrder` numbering at index 2, continuing after the
inherited `frameType` at index 1. `SameFrame.getOffsetDelta()` widens the signed `byte` return of
`getFrameType()` to `short`, and `SameLocals1StackItem.getOffsetDelta()` subtracts `64` for the
same reason — both compact forms store the delta in the type byte instead of a field. No frame
resolves its constant pool indices: `ItemObject.getConstantPoolIndex()` and
`ItemUninitialized.getOffset()` stay raw `short` values.
