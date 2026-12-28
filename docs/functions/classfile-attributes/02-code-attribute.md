# Code Attribute Function

## Description

`CodeAttribute` is the attribute that carries the bytecode of a method: the operand stack and local
variable sizes, the `code[]` byte array, the exception handler table and the attributes of the
method body itself (`LineNumberTable`, `LocalVariableTable`, `StackMapTable`, …). On top of the
raw bytes it exposes a derived, structured instruction list, and it deliberately tolerates a
`code[]` array it cannot decode so that reading and writing the file stay lossless.

## Key Features

- **Declared layout.** Field order continues the base header: `maxStack` (3), `maxLocals` (4),
  `codeLength` (5), `code` (6, `@ContainerSize(fieldName = "codeLength")`),
  `exceptionTableLength` (7), `exceptionTableList` (8,
  `@ContainerSize(fieldName = "exceptionTableLength")`), `attributesCount` (9) and `attributeList`
  (10, `@ContainerSize(fieldName = "attributesCount")` with
  `@Inject(fieldName = "constantPoolList")` so nested attributes can resolve their own names).
- **Nested attributes.** `CodeAttribute` implements `HasAttributeList` and exposes
  `getAttributeList()` / `setAttributeList(List<Attribute>)`, the attributes of the method body.
- **Exception handlers.** `getExceptionTableList()` returns `List<ExceptionTable>`;
  `getExceptionTableLength()` / `setExceptionTableLength(short)` expose the count field.
- **Derived instruction list.** `setCode(byte[])` builds an `OperationList` from the bytes with
  `OperationListLoader` over a `ByteArrayInputStream`, stores it in the transient `operationList`
  field, and pushes the constant pool down to every decoded instruction
  (`operation.setConstantPoolList(constantPoolList)`). `getOperationList()` returns it.
- **Parse failures are kept, not thrown.** When the loader raises `FieldReadException`, the
  instruction list is set to `null` and the failure is recorded in the transient
  `operationListError` field as a `FieldReadException` naming the offset of the instruction that
  could not be read; `getOperationListError()` returns it (`null` when the list was parsed). A
  `log` at `Level.FINE` records the same message.
- **`code[]` stays authoritative.** The bytes in `getCode()` are always what the file contained;
  the instruction list and its error are derived state.

## Related Documentation

### Technical Details
- [Attribute Model Design](../../design/classfile-attributes/01-attribute-model-design.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/attribute/CodeAttribute.java` - the attribute and its derived instruction list
- `src/main/java/annotate4j/classfile/structure/HasAttributeList.java` - the interface exposing `getAttributeList()`
- `src/main/java/annotate4j/classfile/loader/OperationListLoader.java` - the loader that decodes `code[]`

### Related Functions
- [Attribute Dispatch and Unknown Attributes](./01-attribute-dispatch.md) - how the nested `attributeList` entries are read
- [Bootstrap Method and Stack Map Attributes](./07-bootstrap-and-stackmap.md) - `StackMapTable`, one of the attributes a `Code` attribute carries

## Implementation Notes

`operationList` and `operationListError` are `transient`: they are not fields of the format and are
not written back. The error message is built as `"The instruction list of the Code attribute could
not be parsed: the instruction at offset " + offset + " of code[] could not be read: " +
fre.getMessage()`, where `offset` comes from `OperationList.getCurrentOpcodeOffset()` of the root
list, and the original exception is kept as the cause. The `@Inject(fieldName = "constantPoolList")`
on `attributeList` is what makes `Attribute.getInheritor()` work for the attributes nested in the
method body.
