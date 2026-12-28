# Class File Attributes Design

The design of the `annotate4j.classfile.structure.attribute` package: how the `attribute_info`
structures of a class file are modelled as annotated field-order classes, how the attribute name in
the constant pool selects the class that reads the body (`Attribute.getInheritor()`), how counts
declare the size of everything that follows them (`@ContainerSize`), why undefined attributes are
kept byte for byte in `UnknownAttribute`, and how `CodeAttribute` derives an instruction list while
leaving `code[]` authoritative.

## Documents

- [Attribute Model Design](./classfile-attributes/01-attribute-model-design.md) - the header and dispatch, the name table, the fallback, the derived instruction list and the nested rows
