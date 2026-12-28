# Class File Constant Pool

The `annotate4j.classfile.structure.constantpool` package is the model of the
`constant_pool` table of a class file: one class per `CONSTANT_*_info` structure, a base class
that picks the right one from the one-byte `tag`, and a container that holds the whole table.
`ConstantPoolItem` declares the `tag` field and maps every tag value to its structure class in a
static table, so the generic reader of the binary format can instantiate the entry the file
actually contains (`getInheritor()`); every entry carries a reference to the list it belongs to
(`getConstantPoolList()`) and resolves the indices of its operands through
`getConstantPoolEntry(short)`, which masks the signed `short` before addressing the pool.
`ConstantPoolContainer` pairs the `constant_pool_count` counter with the list the reader fills
with `constant_pool_count - 1` positions; `LongInfo` and `DoubleInfo` are marked with
`@EntrySize(value = 2, index = 1)` because the format gives them two positions, and the loader
stores a `null` placeholder in the position they do not own. The structures are plain annotated
models — `@FieldOrder` on every field, `@ContainerSize(fieldName = "length")` for variable-length
bodies — with `toString()` implementations on the entries that reference other entries, so a
resolved reference prints the text it stands for.

## Documents

- [Constant Pool Container and Entry Indexing](./classfile-constant-pool/01-constant-pool-container-and-indexing.md) - `ConstantPoolContainer`, `ConstantPoolItem`, the tag-to-class table, `getInheritor()` / `getInheritors()` and pool-index resolution
- [Name, Type and String Constants](./classfile-constant-pool/02-name-type-and-string-constants.md) - `Utf8Info`, `StringInfo`, `NameAndTypeInfo` and `ClassInfo`
- [Numeric Constants](./classfile-constant-pool/03-numeric-constants.md) - `FourByteNumberInfo` (`IntegerInfo`, `FloatInfo`) and `EightByteNumberInfo` (`LongInfo`, `DoubleInfo`) with their two-position layout
- [Member References](./classfile-constant-pool/04-member-references.md) - `CommonRefInfo` with `FieldRefInfo`, `MethodRefInfo` and `InterfaceMethodRefInfo`
- [Method Handles, Method Types and Dynamic Constants](./classfile-constant-pool/05-method-handles-and-dynamic-constants.md) - `MethodHandleInfo`, `MethodTypeInfo` and `CommonDynamicInfo` (`DynamicInfo`, `InvokeDynamicInfo`)
- [Module and Package Constants](./classfile-constant-pool/06-module-and-package-constants.md) - `ModuleInfo` and `PackageInfo`

## Design

- [Constant Pool Model Design](../design/classfile-constant-pool/01-constant-pool-model-design.md) - how tagged dispatch, the annotated field-order model, the two-position entries and index resolution fit together
- [Design index](../design/classfile-constant-pool.md)
