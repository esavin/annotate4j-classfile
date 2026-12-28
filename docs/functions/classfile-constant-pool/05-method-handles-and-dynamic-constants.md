# Method Handles, Method Types and Dynamic Constants Function

## Description

These entries belong to the parts of the pool added with `invokedynamic` and with dynamically-computed
constants. `MethodHandleInfo` describes a method handle with a reference kind and a pool index;
`MethodTypeInfo` points at a method descriptor; `CommonDynamicInfo` is the two-index shape shared by
`DynamicInfo` and `InvokeDynamicInfo` — a bootstrap method table index plus a name-and-type index.
Each carries a `@Since` annotation naming the class file version that first defined it.

## Key Features

- **Method handles.** `MethodHandleInfo.getReferenceKind()` returns the `reference_kind` item (1 to 9
  per the specification, the kind of handle) and `getReferenceIndex()` the `reference_index` item, an
  index into the constant pool. The class is annotated `@Since(major = 51)`.
- **Method types.** `MethodTypeInfo.getDescriptorIndex()` addresses the `CONSTANT_Utf8_info` entry
  holding a method descriptor. The class is annotated `@Since(major = 51)`.
- **Dynamic constants.** `CommonDynamicInfo.getBootstrapMethodAttrIndex()` addresses the
  `bootstrap_methods` array of the bootstrap method table, and `getNameAndTypeIndex()` a
  `CONSTANT_NameAndType_info` entry.
- **Version distinction of the two dynamic entries.** `InvokeDynamicInfo` is `@Since(major = 51)` and
  is registered for tag 18; `DynamicInfo` is `@Since(major = 55)` and is registered for tag 17.

## Related Documentation

### Technical Details
- [Design doc](../../design/classfile-constant-pool/01-constant-pool-model-design.md) - design overview
### Source Files
- src/main/java/annotate4j/classfile/structure/constantpool/MethodHandleInfo.java - `CONSTANT_MethodHandle_info` (tag 15) with `referenceKind` and `referenceIndex`
- src/main/java/annotate4j/classfile/structure/constantpool/MethodTypeInfo.java - `CONSTANT_MethodType_info` (tag 16) with `descriptorIndex`
- src/main/java/annotate4j/classfile/structure/constantpool/CommonDynamicInfo.java - shared `bootstrapMethodAttrIndex` and `nameAndTypeIndex`
- src/main/java/annotate4j/classfile/structure/constantpool/DynamicInfo.java - `CONSTANT_Dynamic_info` (tag 17)
- src/main/java/annotate4j/classfile/structure/constantpool/InvokeDynamicInfo.java - `CONSTANT_InvokeDynamic_info` (tag 18)
- src/main/java/annotate4j/classfile/version/Since.java - the annotation that records the first class file version of the structure
### Related Functions
- [Name, Type and String Constants](./02-name-type-and-string-constants.md) - the `Utf8Info` and `NameAndTypeInfo` entries these resolve to
- [Constant Pool Container and Entry Indexing](./01-constant-pool-container-and-indexing.md) - the tag table that registers tags 15 to 18

## Implementation Notes

`DynamicInfo` and `InvokeDynamicInfo` are empty subclasses of `CommonDynamicInfo`; the two entries
have the same two items in the same order (`@FieldOrder(index = 2)` and `@FieldOrder(index = 3)` on
`CommonDynamicInfo`), and only the tag and the `@Since` version separate them. Neither the handle
kind nor the bootstrap method table is interpreted in this package: `referenceKind`,
`referenceIndex` and `bootstrapMethodAttrIndex` are exposed as read.

`@Since` is read reflectively by the validator; `MethodHandleInfo`, `MethodTypeInfo`,
`InvokeDynamicInfo`, `DynamicInfo`, `ModuleInfo` and `PackageInfo` are the classes of this package
that carry it.
