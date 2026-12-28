# Module and Package Constants Function

## Description

Two entries exist for the module system: `ModuleInfo` names a module and `PackageInfo` names a package
exported or opened by a module. Both carry a single `nameIndex` into a `CONSTANT_Utf8_info` entry and
are annotated `@Since(major = 53)`.

## Key Features

- **Module constants.** `ModuleInfo.getNameIndex()` addresses the UTF-8 entry holding a module name;
  the class is registered for tag 19 and annotated `@Since(major = 53)`.
- **Package constants.** `PackageInfo.getNameIndex()` addresses the UTF-8 entry holding a package
  name in internal form; the class is registered for tag 20 and annotated `@Since(major = 53)`.

## Related Documentation

### Technical Details
- [Design doc](../../design/classfile-constant-pool/01-constant-pool-model-design.md) - design overview
### Source Files
- src/main/java/annotate4j/classfile/structure/constantpool/ModuleInfo.java - `CONSTANT_Module_info` (tag 19)
- src/main/java/annotate4j/classfile/structure/constantpool/PackageInfo.java - `CONSTANT_Package_info` (tag 20)
### Related Functions
- [Name, Type and String Constants](./02-name-type-and-string-constants.md) - the `Utf8Info` entry the name index resolves to
- [Constant Pool Container and Entry Indexing](./01-constant-pool-container-and-indexing.md) - the tag table that registers tags 19 and 20

## Implementation Notes

Neither class overrides `toString()`, so an entry prints as the default `Object` text; the name is
reached through `getNameIndex()` and a lookup of the addressed `Utf8Info` in the injected pool. Both
fields are `@FieldOrder(index = 2)`: the tag of `ConstantPoolItem` is item 1 and the name index is the
only operand the format gives these structures.
