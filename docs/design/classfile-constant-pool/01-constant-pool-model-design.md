# Constant Pool Model Design

## Overview

Every `CONSTANT_*_info` structure of the class file format is a class of the package
`annotate4j.classfile.structure.constantpool`, all of them extending `ConstantPoolItem`. The model is
declarative: the fields of a structure are declared in binary order with `@FieldOrder` and the
variable-length ones are sized with `@ContainerSize`, so the generic reader of
`annotate4j.core.bin` can read the pool without any per-entry code. What the reader cannot know is
which class to instantiate, and that is what the tag table on `ConstantPoolItem` answers.

## Architecture / Components

### `ConstantPoolItem` — the entry base class

**File:** src/main/java/annotate4j/classfile/structure/constantpool/ConstantPoolItem.java
**Purpose:** holds the `tag` item, maps it to the structure class, and resolves pool indices for the
subordinates that reference other entries.
**API / Interface:**

```java
public class ConstantPoolItem implements HasInheritor<ConstantPoolItem> {
    private final static Map<Byte, Class<? extends ConstantPoolItem>> m = new HashMap<>();

    private List<ConstantPoolItem> constantPoolList;

    @FieldOrder(index = 1)
    private byte tag;

    @Override
    public Class<? extends ConstantPoolItem> getInheritor() throws InheritorNotFoundException {
        Class<? extends ConstantPoolItem> clazz = m.get(tag);
        if (clazz == null) {
            throw new InheritorNotFoundException(this.getClass().getName(), String.valueOf(tag));
        }
        return clazz;
    }

    protected ConstantPoolItem getConstantPoolEntry(short index) {
        return getConstantPoolList().get((index & 0xFFFF) - 1);
    }
}
```

`getInheritors()` returns `m.values()`, so the set of readable entries is exactly the values of the
table. The table is filled in a static initializer and covers tags 1, 3, 4, 5, 6, 7, 8, 9, 10, 11,
12, 15, 16, 17, 18, 19, 20.

### `ConstantPoolContainer` — the counted table

**File:** src/main/java/annotate4j/classfile/structure/constantpool/ConstantPoolContainer.java
**Purpose:** pairs the `constant_pool_count` counter with the list of entries.
**API / Interface:**

```java
    @FieldOrder(index = 1)
    private short constantPoolCount;

    @FieldOrder(index = 2)
    @ContainerSize(fieldName = "constantPoolCount", corrector = -1)
    private List<ConstantPoolItem> constantPoolList;
```

The `corrector = -1` is the format's rule: index 0 of the pool is not an entry, so the table holds
`constant_pool_count - 1` positions. `ClassFile`
(`src/main/java/annotate4j/classfile/structure/ClassFile.java`) declares the same pair, with
`@Inject(fieldName = "constantPoolList")` on its later containers, which is how the pool reaches the
fields, methods and attributes of the class file.

### Structure families

The concrete structures are grouped by the shape of their operands, and the intermediate classes are
reused rather than duplicated:

- `FourByteNumberInfo` (`IntegerInfo`, `FloatInfo`) — one `int` item.
- `EightByteNumberInfo` (`LongInfo`, `DoubleInfo`) — `highBytes` and `lowBytes`, annotated
  `@EntrySize(value = 2, index = 1)`.
- `CommonRefInfo` (`FieldRefInfo`, `MethodRefInfo`, `InterfaceMethodRefInfo`) — `classIndex` and
  `nameAndTypeIndex`.
- `CommonDynamicInfo` (`DynamicInfo`, `InvokeDynamicInfo`) — `bootstrapMethodAttrIndex` and
  `nameAndTypeIndex`.
- Structures with their own single index: `ClassInfo` and `ModuleInfo` / `PackageInfo` (`nameIndex`),
  `StringInfo` (`stringIndex`), `MethodTypeInfo` (`descriptorIndex`), `NameAndTypeInfo`
  (`nameIndex` + `descriptorIndex`), `MethodHandleInfo` (`referenceKind` + `referenceIndex`).
- `Utf8Info` — `length` plus a `bytes` array sized by it.

`DynamicInfo` and `InvokeDynamicInfo` and the three reference classes are empty subclasses: the tag
is what makes them different structures, and the shared layout lives in the parent.

## Design Decisions

**Dispatch on the tag instead of a switch in the reader.** `ConstantPoolItem` implements
`HasInheritor<ConstantPoolItem>`, and the generic reader asks the base instance it has just read the
tag of for its subclass. The same mechanism is used by `Attribute`, `Operation`, `Type`,
`VerificationTypeInfo` and `ElementValue` in the sibling packages, so the whole model is driven by
the same convention. An unknown tag is not silently ignored: `getInheritor()` throws
`InheritorNotFoundException` with the class name and the tag value.

**Indices as signed `short`.** The model keeps every pool index in a `short`, as the format stores it.
The value is unsigned 16-bit, so an index from 32768 on is negative as a `short`;
`getConstantPoolEntry(short)` therefore masks before addressing: `(index & 0xFFFF) - 1`. Consumers
outside the package apply the same mask when they address the list directly.

**Two-position entries are declared, not special-cased.** `LongInfo` and `DoubleInfo` carry
`@EntrySize(value = 2, index = 1)`
(`src/main/java/annotate4j/classfile/structure/annotation/EntrySize.java`). The reader
(`src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java`, method
`addListElement(Field, List, Object)`) adds the entry at position `index()` and a `null` placeholder
in every other position it occupies, and reports `value()` positions consumed. The list keeps one
element per pool index and its size stays `constant_pool_count - 1`, so an index addresses
`list.get(index - 1)` for every entry of the table.

**Text resolution lives on the entry.** `ClassInfo`, `StringInfo`, `NameAndTypeInfo` and
`CommonRefInfo` override `toString()` to print what they reference rather than their indices, which is
what makes the `toString()` of an operation pointing into the pool readable. The cost is a
dependency on the injected list: `toString()` on an entry whose pool was never set fails with a
`NullPointerException`.

**Modified UTF-8 is decoded once, bytes stay authoritative.** `Utf8Info.setBytes(byte[])` keeps the
raw bytes and computes `bytesStr` through `ModifiedUtf8.decode(bytes)`
(`src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java`). A malformed sequence decodes to
`U+FFFD` instead of failing, and the file is written back from `bytes`, so whether a constant is well
formed stays a question for a validator.

**Format versions on the classes.** The entries that appeared after the first format carry
`@Since(major = …)` (`src/main/java/annotate4j/classfile/version/Since.java`):
`MethodHandleInfo`, `MethodTypeInfo` and `InvokeDynamicInfo` at 51, `ModuleInfo` and `PackageInfo` at
53, `DynamicInfo` at 55. `@Since` is retained at runtime so the validator can read it from the class
of each loaded object.

## Source Files

- src/main/java/annotate4j/classfile/structure/constantpool/ConstantPoolItem.java - base class, tag table, `getInheritor()` / `getInheritors()`, index resolution
- src/main/java/annotate4j/classfile/structure/constantpool/ConstantPoolContainer.java - `constant_pool_count` and the entry list
- src/main/java/annotate4j/classfile/structure/constantpool/Utf8Info.java - modified UTF-8 constant, raw bytes plus decoded text
- src/main/java/annotate4j/classfile/structure/constantpool/CommonRefInfo.java - shared layout of the field, method and interface-method references
- src/main/java/annotate4j/classfile/structure/constantpool/CommonDynamicInfo.java - shared layout of `DynamicInfo` and `InvokeDynamicInfo`
- src/main/java/annotate4j/classfile/structure/constantpool/FourByteNumberInfo.java - four-byte numeric item
- src/main/java/annotate4j/classfile/structure/constantpool/EightByteNumberInfo.java - eight-byte numeric item with `@EntrySize(value = 2, index = 1)`
- src/main/java/annotate4j/classfile/structure/constantpool/MethodHandleInfo.java - method handle constant
- src/main/java/annotate4j/classfile/structure/annotation/EntrySize.java - annotation declaring a multi-position entry
- src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java - reader hook that stores an entry in the positions it occupies
- src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java - decoder and encoder behind `Utf8Info.bytesStr`
- src/main/java/annotate4j/classfile/version/Since.java - annotation recording the first class file version of a structure

## Related Documentation

- [classfile-constant-pool Functions](../../functions/classfile-constant-pool.md) - what the module does from the user's side
- [classfile-constant-pool Design Index](../classfile-constant-pool.md) - the design index of the module
