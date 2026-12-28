# Constant Pool Container and Entry Indexing Function

## Description

This cluster is the frame every other structure of the package hangs from. `ConstantPoolContainer`
models the head of the pool — the `constant_pool_count` counter followed by the entries — and
`ConstantPoolItem` is the base class of every entry: it holds the `tag`, translates that tag into
the concrete structure class, keeps a back-reference to the list the entry lives in and resolves a
pool index to the entry it addresses.

## Key Features

- **Tag dispatch.** `ConstantPoolItem.getInheritor()` reads the `tag` of the entry and returns the
  structure class registered for it; an unknown tag raises `InheritorNotFoundException` carrying the
  class name and the tag value.
- **Enumerating the supported structures.** `getInheritors()` returns every class of the table, which
  is how the generic reader knows the set of possible entry types.
- **Self-resolving entries.** `getConstantPoolList()` / `setConstantPoolList(List<ConstantPoolItem>)`
  carry the whole pool into each entry, and `getConstantPoolEntry(short index)` addresses an entry by
  its 1-based class-file index, masking the signed `short` first (`(index & 0xFFFF) - 1`).
- **Counted container.** `ConstantPoolContainer` declares `@ContainerSize(fieldName = "constantPoolCount",
  corrector = -1)`, so the list holds exactly one position per pool index.

## Related Documentation

### Technical Details
- [Design doc](../../design/classfile-constant-pool/01-constant-pool-model-design.md) - design overview
### Source Files
- src/main/java/annotate4j/classfile/structure/constantpool/ConstantPoolItem.java - base class, tag table, index resolution
- src/main/java/annotate4j/classfile/structure/constantpool/ConstantPoolContainer.java - `constant_pool_count` plus the entry list
### Related Functions
- [Name, Type and String Constants](./02-name-type-and-string-constants.md) - the entries that resolve most indices
- [Numeric Constants](./03-numeric-constants.md) - the two-position entries of the table
- [Member References](./04-member-references.md) - entries pointing at a class and a name-and-type

## Implementation Notes

The tag table is the `private final static Map<Byte, Class<? extends ConstantPoolItem>> m` filled in
the static initializer of `ConstantPoolItem`:

| tag | structure |
| --- | --- |
| 1 | `Utf8Info` |
| 3 | `IntegerInfo` |
| 4 | `FloatInfo` |
| 5 | `LongInfo` |
| 6 | `DoubleInfo` |
| 7 | `ClassInfo` |
| 8 | `StringInfo` |
| 9 | `FieldRefInfo` |
| 10 | `MethodRefInfo` |
| 11 | `InterfaceMethodRefInfo` |
| 12 | `NameAndTypeInfo` |
| 15 | `MethodHandleInfo` |
| 16 | `MethodTypeInfo` |
| 17 | `DynamicInfo` |
| 18 | `InvokeDynamicInfo` |
| 19 | `ModuleInfo` |
| 20 | `PackageInfo` |

`tag` is declared `@FieldOrder(index = 1)`, so the reader consumes the tag byte before the operands
of the concrete subclass. `getConstantPoolEntry` is `protected` and casts nothing: the caller casts
the returned `ConstantPoolItem` to the structure it expects (for example `Utf8Info` in
`ClassInfo.toString()`). Outside this package the same addressing is done directly on the injected
list, for instance in `src/main/java/annotate4j/classfile/structure/operation/Operation.java`.

`ConstantPoolContainer` is not referenced from `ClassFile` — `src/main/java/annotate4j/classfile/structure/ClassFile.java`
carries its own `constantPoolCount` / `constantPoolList` pair with the same `@ContainerSize`
corrector — but it declares the same shape for structures that embed a pool.
