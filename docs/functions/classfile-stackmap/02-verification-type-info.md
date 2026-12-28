# Verification Type Information Function

## Description

The value layer of the stack map: `VerificationTypeInfo` describes one local variable or one
operand stack slot of a frame. It starts with a single `tag` byte, and that tag selects the item
class that reads any trailing data. Seven of the nine items are empty marker classes carrying only
the tag; only `ItemObject` (a constant pool index) and `ItemUninitialized` (a bytecode offset) add
a field. Frames reference these objects through their `stackItem`, `locals` and `stack` fields.

## Key Features

### Tag dispatch (`VerificationTypeInfo`)

- `tag` is read first (`@FieldOrder(index = 1)`); the static map `m` holds the nine names and
  classes the dispatch can return.
- `getInheritor()` switches on `tag`:

  | `tag` | name | class |
  |---|---|---|
  | `0` | `ITEM_Top` | `ItemTop` |
  | `1` | `ITEM_Integer` | `ItemInteger` |
  | `2` | `ITEM_Float` | `ItemFloat` |
  | `3` | `ITEM_Double` | `ItemDouble` |
  | `4` | `ITEM_Long` | `ItemLong` |
  | `5` | `ITEM_Null` | `ItemNull` |
  | `6` | `ITEM_UninitializedThis` | `ItemUninitializedThis` |
  | `7` | `ITEM_Object` | `ItemObject` |
  | `8` | `ITEM_Uninitialized` | `ItemUninitialized` |

- A tag outside that set leaves the name unset and `getInheritor()` throws
  `InheritorNotFoundException(this.getClass().getName(), String.valueOf(tag))`.
- `getInheritors()` returns `m.values()`; `getTag()` / `setTag(byte)` expose the tag byte.

### The item classes

- **Marker items** — `ItemTop`, `ItemInteger`, `ItemFloat`, `ItemDouble`, `ItemLong`, `ItemNull`,
  `ItemUninitializedThis`: each extends `VerificationTypeInfo` and declares no further field, so
  the tag byte is the whole item.
- **`ItemObject`** — adds `constantPoolIndex` (`@FieldOrder(index = 2)`) with
  `getConstantPoolIndex()` / `setConstantPoolIndex(short)`; the index points into the class file
  constant pool but is kept as a raw `short`.
- **`ItemUninitialized`** — adds `offset` (`@FieldOrder(index = 2)`) with `getOffset()` /
  `setOffset(short)`; the offset of the `new` instruction that created the uninitialized object.

## Related Documentation

### Technical Details
- [Stack Map Model Design](../../design/classfile-stackmap/01-stack-map-model.md) - design overview
- [Stack Map Frames](./01-stack-map-frames.md) - the frames whose `locals` and `stack` hold these items

### Source Files
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/VerificationTypeInfo.java` - base item, `tag`, switch dispatch
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemTop.java` - `ITEM_Top` marker
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemInteger.java` - `ITEM_Integer` marker
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemFloat.java` - `ITEM_Float` marker
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemDouble.java` - `ITEM_Double` marker
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemLong.java` - `ITEM_Long` marker
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemNull.java` - `ITEM_Null` marker
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemUninitializedThis.java` - `ITEM_UninitializedThis` marker
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemObject.java` - `ITEM_Object` with `constantPoolIndex`
- `src/main/java/annotate4j/classfile/structure/stackmapframe/vti/ItemUninitialized.java` - `ITEM_Uninitialized` with `offset`

## Implementation Notes

`VerificationTypeInfo` implements `HasInheritor<VerificationTypeInfo>` from `annotate4j.core`, so
the generic reader substitutes the selected `Item*` subclass for the base instance mid-read; the
two items that carry data therefore number their field `@FieldOrder(index = 2)`, continuing after
the inherited `tag`. Dispatch here is a `switch` on the exact tag value, in contrast to the
`StackMapFrame` dispatch, which compares `frameType` against ranges. The classes hold no reference
to the constant pool, so `ItemObject.getConstantPoolIndex()` is a bare index and callers resolve it
themselves.
