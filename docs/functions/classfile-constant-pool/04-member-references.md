# Member References Function

## Description

`CommonRefInfo` is the shared shape of the three reference constants — a reference to a field, to a
method and to an interface method. Each of them names a class through `classIndex` and a name plus
descriptor through `nameAndTypeIndex`, both indices into the same pool, and prints the resolved pair
from `toString()`.

## Key Features

- **Two indices, two operands.** `CommonRefInfo.getClassIndex()` addresses the `CONSTANT_Class_info`
  entry and `CommonRefInfo.getNameAndTypeIndex()` the `CONSTANT_NameAndType_info` entry.
- **Resolved text.** `toString()` prints the class entry's text, two spaces, then the name-and-type
  entry's text, so a reference reads as the member it points at.
- **Three tag-only subclasses.** `FieldRefInfo` (tag 9), `MethodRefInfo` (tag 10) and
  `InterfaceMethodRefInfo` (tag 11) declare nothing beyond the superclass; their distinction is the
  `tag`.

## Related Documentation

### Technical Details
- [Design doc](../../design/classfile-constant-pool/01-constant-pool-model-design.md) - design overview
### Source Files
- src/main/java/annotate4j/classfile/structure/constantpool/CommonRefInfo.java - `classIndex` and `nameAndTypeIndex` plus the resolved `toString()`
- src/main/java/annotate4j/classfile/structure/constantpool/FieldRefInfo.java - `CONSTANT_Fieldref_info` (tag 9)
- src/main/java/annotate4j/classfile/structure/constantpool/MethodRefInfo.java - `CONSTANT_Methodref_info` (tag 10)
- src/main/java/annotate4j/classfile/structure/constantpool/InterfaceMethodRefInfo.java - `CONSTANT_InterfaceMethodref_info` (tag 11)
### Related Functions
- [Name, Type and String Constants](./02-name-type-and-string-constants.md) - the `ClassInfo` and `NameAndTypeInfo` entries these references resolve to
- [Constant Pool Container and Entry Indexing](./01-constant-pool-container-and-indexing.md) - the tag table that maps 9, 10 and 11 to these classes

## Implementation Notes

`CommonRefInfo` is not abstract: the tag table registers the three concrete subclasses, and code that
wants to read a member reference generically casts a resolved entry to `CommonRefInfo` — the
operations of `src/main/java/annotate4j/classfile/structure/operation/Operation.java` do exactly
that and then follow `getNameAndTypeIndex()` to a `NameAndTypeInfo`.

`toString()` resolves through `getConstantPoolEntry(short)`, so it needs the pool injected into the
entry; it prints the class text from the class entry's own `toString()` rather than casting that
entry to a `Utf8Info`, while the name-and-type entry is cast to `NameAndTypeInfo`.
