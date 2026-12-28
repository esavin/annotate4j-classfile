# Source, Debug and Marker Attributes Function

## Description

The small attributes a compiler adds for debugging and for the language-level information the raw
class file format has no other place for: the source file name, the source debug extension, line
number and local variable tables, the constant value of a field, the generic signature, and the two
empty marker attributes that flag a declaration as deprecated or synthetic. They carry no nested
structure — a single constant pool index, a table of small rows, or nothing at all.

## Key Features

- **`SourceFileAttribute`** (`"SourceFile"`): a single `sourceFileIndex` (3);
  `getSourceFileIndex()` / `setSourceFileIndex(short)`.
- **`SourceDebugExtensionAttribute`** (`"SourceDebugExtension"`, `@Since(major = 49)`): the whole
  body in `byte[] debugExtension` (3), `@ContainerSize(fieldName = "attributeLength")`, so the
  bytes are read and written unchanged.
- **`LineNumberTableAttribute`** (`"LineNumberTable"`): `lineNumberTableLength` (3) and
  `List<LineNumberTable> lineNumberTableList` (4, `@ContainerSize(fieldName =
  "lineNumberTableLength")`).
- **`LocalVariableTableAttribute`** (`"LocalVariableTable"`): `localVariableTableLength` (3) and
  `List<LocalVariableTable> localVariableTableList` (4).
- **`LocalVariableTypeTableAttribute`** (`"LocalVariableTypeTable"`, `@Since(major = 49)`):
  `localVariableTypeTableLength` (3) and `List<LocalVariableTypeTable> localVariableTypeTableList`
  (4).
- **`ConstantValueAttribute`** (`"ConstantValue"`): a single `constantValueIndex` (3), the constant
  pool entry that is the value of a static final field.
- **`SignatureAttribute`** (`"Signature"`, `@Since(major = 49)`): a single `signatureIndex` (3), the
  constant pool entry that holds the generic signature.
- **`DeprecatedAttribute`** (`"Deprecated"`) and **`SyntheticAttribute`** (`"Synthetic"`): empty
  subclasses of `Attribute` — they declare no body field, so only the six header bytes are read and
  the attribute length is zero.

## Related Documentation

### Technical Details
- [Attribute Model Design](../../design/classfile-attributes/01-attribute-model-design.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/attribute/SourceFileAttribute.java` - the source file name index
- `src/main/java/annotate4j/classfile/structure/attribute/SourceDebugExtensionAttribute.java` - the raw debug extension bytes
- `src/main/java/annotate4j/classfile/structure/attribute/LineNumberTableAttribute.java` - the line number table
- `src/main/java/annotate4j/classfile/structure/attribute/LocalVariableTableAttribute.java` - the local variable table
- `src/main/java/annotate4j/classfile/structure/attribute/LocalVariableTypeTableAttribute.java` - the local variable type table
- `src/main/java/annotate4j/classfile/structure/attribute/ConstantValueAttribute.java` - the constant value of a field
- `src/main/java/annotate4j/classfile/structure/attribute/SignatureAttribute.java` - the generic signature index
- `src/main/java/annotate4j/classfile/structure/attribute/DeprecatedAttribute.java`, `SyntheticAttribute.java` - the empty marker attributes

### Related Functions
- [Attribute Dispatch and Unknown Attributes](./01-attribute-dispatch.md) - the table entries for these names
- [Code Attribute](./02-code-attribute.md) - the attribute whose nested attribute list carries the line number and local variable tables

## Implementation Notes

`LineNumberTable`, `LocalVariableTable` and `LocalVariableTypeTable` are row classes of
`annotate4j.classfile.structure`, outside this package. The
`Deprecated` and `Synthetic` classes have no fields at all: their meaning is entirely in the
presence of the attribute, which the readers report through the concrete subclass of the entry.
