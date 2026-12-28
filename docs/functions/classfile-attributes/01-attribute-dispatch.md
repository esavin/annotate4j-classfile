# Attribute Dispatch and Unknown Attributes Function

## Description

Every `attribute_info` structure of a class file — on the class, on a field, on a method, inside a
`Code` attribute or on a record component — begins with the same two fields,
`attribute_name_index` and `attribute_length`. `Attribute` reads those two fields and then decides
which class reads the rest of the body: the name in the constant pool selects the predefined
attribute class, and any name the specification does not define selects `UnknownAttribute`, which
keeps the body uninterpreted. This cluster is the entry point of every attribute table in the
file.

## Key Features

- **The common header.** `Attribute` declares `attributeNameIndex` (`@FieldOrder(index = 1)`) and
  `attributeLength` (`@FieldOrder(index = 2)`) with `getAttributeNameIndex()`,
  `setAttributeNameIndex(short)`, `getAttributeLength()` and `setAttributeLength(int)`.
  Subclasses continue the field order from index 3.
- **Name resolution.** `getInheritor()` masks the name index to its unsigned value
  (`attributeNameIndex & 0xFFFF`), rejects index `0` or an index beyond the size of
  `constantPoolList` with an `InheritorNotFoundException`, and rejects an entry that is not a
  `Utf8Info` — including the second position of a two-position entry — with the same exception.
  The name is decoded with `ModifiedUtf8.decode(byte[])` from the `Utf8Info` bytes.
- **The predefined attribute table.** A static `Map<String, Class<? extends Attribute>>` maps the
  specification's attribute names to their classes: `"ConstantValue"`, `"Code"`, `"StackMapTable"`,
  `"Exceptions"`, `"InnerClasses"`, `"EnclosingMethod"`, `"Synthetic"`, `"Signature"`,
  `"SourceFile"`, `"SourceDebugExtension"`, `"LineNumberTable"`, `"LocalVariableTable"`,
  `"LocalVariableTypeTable"`, `"Deprecated"`, `"RuntimeVisibleAnnotations"`,
  `"RuntimeInvisibleAnnotations"`, `"RuntimeVisibleParameterAnnotations"`,
  `"RuntimeInvisibleParameterAnnotations"`, `"RuntimeVisibleTypeAnnotations"`,
  `"RuntimeInvisibleTypeAnnotations"`, `"AnnotationDefault"`, `"BootstrapMethods"`,
  `"MethodParameters"`, `"Module"`, `"ModulePackages"`, `"ModuleMainClass"`, `"NestHost"`,
  `"NestMembers"`, `"Record"`, `"PermittedSubclasses"`.
- **Unknown attributes.** A name outside the table resolves to `UnknownAttribute`. Its body is a
  single `byte[] info` sized by `@ContainerSize(fieldName = "attributeLength")`, so the bytes are
  read and written back unchanged. `getName()` renders the name from the constant pool (or
  `"#<index>"` when the index leads to no `Utf8Info`), and `toString()` prints the name, the body
  length and a hex preview of the leading bytes, for example `ModuleTarget: 2 byte(s): 00 00`.
  `UnknownAttribute` is deliberately absent from the table: it is never looked up by a name of its
  own.
- **The constant pool link.** `setConstantPoolList(List<ConstantPoolItem>)` /
  `getConstantPoolList()` carry the pool of the class file the attribute was read from; the
  readers inject it where an attribute declares it (for example inside `CodeAttribute`'s nested
  attribute list).
- **The inheritor list.** `getInheritors()` returns an unmodifiable collection of the table's
  classes with `UnknownAttribute` appended — the set of classes a validator walks. It implements
  `HasInheritor<Attribute>`.

## Related Documentation

### Technical Details
- [Attribute Model Design](../../design/classfile-attributes/01-attribute-model-design.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/attribute/Attribute.java` - header fields, the name-to-class table and `getInheritor()`
- `src/main/java/annotate4j/classfile/structure/attribute/UnknownAttribute.java` - the fallback for names outside the table

### Related Functions
- [Code Attribute](./02-code-attribute.md) - the attribute whose nested attribute list is read with the same dispatch
- [Module Attributes](./03-module-attributes.md) - `"Module"`, `"ModulePackages"` and `"ModuleMainClass"` are table entries

## Implementation Notes

`getInheritor()` throws `InheritorNotFoundException` rather than returning `UnknownAttribute` when
`attribute_name_index` itself cannot be resolved: an unresolvable name is a malformed file, while a
resolvable name that is simply not a predefined attribute is a legal extension. The error messages
name the index and the size of the pool, or the class of the entry that is not a
`CONSTANT_Utf8_info`.

The `inheritors` collection is built in the static initializer from the values of the table plus
`UnknownAttribute`, and wrapped with `Collections.unmodifiableCollection`.
