# Name, Type and String Constants Function

## Description

Four entries carry the textual payload of a class file: the raw modified-UTF-8 bytes
(`Utf8Info`), a reference to such bytes presented as a `java.lang.String` constant (`StringInfo`), a
name plus descriptor pair (`NameAndTypeInfo`) and a class name (`ClassInfo`). They are the entries
the rest of the model resolves indices into, so each of them exposes plain index getters and a
`toString()` that prints the text it stands for.

## Key Features

- **Modified UTF-8 decoding at read time.** `Utf8Info.setBytes(byte[])` stores the raw `bytes` and
  decodes them through `ModifiedUtf8.decode(bytes)` into `bytesStr`; a malformed sequence becomes
  `U+FFFD` while the bytes stay exactly as read.
- **Both views of a UTF-8 constant.** `Utf8Info.getBytes()` returns the bytes of the file,
  `Utf8Info.getBytesStr()` the decoded string, and `toString()` returns the string.
- **Variable-length body.** `Utf8Info` declares `@ContainerSize(fieldName = "length")` on `bytes`, so
  the body is sized by the `length` item that precedes it.
- **String constants.** `StringInfo.getStringIndex()` addresses the `CONSTANT_Utf8_info` entry whose
  text the constant stands for; `toString()` prints that text.
- **Name and type pairs.** `NameAndTypeInfo` implements `HasDescriptorIndex` and exposes
  `getNameIndex()` and `getDescriptorIndex()`; `toString()` prints the resolved name and descriptor
  separated by two spaces.
- **Class constants.** `ClassInfo.getNameIndex()` addresses the UTF-8 entry holding the name;
  `toString()` returns it.

## Related Documentation

### Technical Details
- [Design doc](../../design/classfile-constant-pool/01-constant-pool-model-design.md) - design overview
### Source Files
- src/main/java/annotate4j/classfile/structure/constantpool/Utf8Info.java - `CONSTANT_Utf8_info`, the `length` / `bytes` pair and the decoded string
- src/main/java/annotate4j/classfile/structure/constantpool/StringInfo.java - `CONSTANT_String_info`
- src/main/java/annotate4j/classfile/structure/constantpool/NameAndTypeInfo.java - `CONSTANT_NameAndType_info`
- src/main/java/annotate4j/classfile/structure/constantpool/ClassInfo.java - `CONSTANT_Class_info`
- src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java - the decoder and encoder the `bytes` are read through
### Related Functions
- [Constant Pool Container and Entry Indexing](./01-constant-pool-container-and-indexing.md) - `getConstantPoolEntry` used by the `toString()` methods
- [Member References](./04-member-references.md) - entries whose operands are a class and a name-and-type

## Implementation Notes

`Utf8Info` decodes in the setter rather than in the getter, so `bytesStr` is only valid once
`setBytes` has run; a `Utf8Info` constructed and never populated returns `null` from
`getBytesStr()`. `ModifiedUtf8` recognizes only the one-, two- and three-byte forms (the null
character as `C0 80`, a supplementary character as two surrogate code units of three bytes each) and
does not accept the four-byte form of standard UTF-8.

The `toString()` methods resolve through the inherited `getConstantPoolEntry(short)` and cast the
result — `((Utf8Info) getConstantPoolEntry(nameIndex)).getBytesStr()` in `ClassInfo` and
`StringInfo`, `((NameAndTypeInfo) getConstantPoolEntry(nameAndTypeIndex))` in `CommonRefInfo`. They
therefore require that the pool has been injected into the entry; an entry whose list is `null`
fails there.

`NameAndTypeInfo` is the only class of the package that implements `HasDescriptorIndex`
(`src/main/java/annotate4j/classfile/structure/HasDescriptorIndex.java`), which lets consumers read
the descriptor of a name-and-type without knowing the concrete class.
