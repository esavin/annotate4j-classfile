# Class File Attributes

The `annotate4j.classfile.structure.attribute` package is the model of the `attribute_info`
structures of a class file. Every attribute starts with the same six bytes —
`attribute_name_index` and `attribute_length` — read by the base class `Attribute`, whose
`getInheritor()` resolves the name through the constant pool of the class file and picks the
subclass that knows the body: the table in `Attribute` maps each predefined attribute name to its
class (`Code`, `Module`, `ModulePackages`, `ModuleMainClass`, `AnnotationDefault`,
`BootstrapMethods`, `MethodParameters`, the annotation attributes, the source/debug attributes,
`InnerClasses`, `EnclosingMethod`, `NestHost`, `NestMembers`, `Record`, `PermittedSubclasses`,
`Exceptions`, `ConstantValue`, `Signature`, `Synthetic`, `Deprecated`, `StackMapTable`, …), and
every name outside that table is read into `UnknownAttribute`, whose body is kept byte for byte in
`info`. The bodies themselves are plain annotated structures: fields declared with `@FieldOrder`
and sized by `@ContainerSize(fieldName = …)` from a count field already read, with nested
structures (`BootstrapMethod`, `RecordComponentInfo`, `Parameter`, and the `module` sub-package:
`Requires`, `Exports`, `Opens`, `Provides`) declared in the same way. Attributes are read where
class files put them — on the class, on a field, on a method, inside a `Code` attribute and on a
record component — and `CodeAttribute` is the one that also derives an `OperationList` from its
`code[]` bytes while keeping those raw bytes authoritative.

## Documents

- [Attribute Dispatch and Unknown Attributes](./classfile-attributes/01-attribute-dispatch.md) - the `Attribute` base class, the name-to-class table, constant pool resolution and the `UnknownAttribute` fallback
- [Code Attribute](./classfile-attributes/02-code-attribute.md) - `CodeAttribute`: stack and locals, `code[]`, the exception table, nested attributes and the derived instruction list
- [Module Attributes](./classfile-attributes/03-module-attributes.md) - `ModuleAttribute` with `Requires`, `Exports`, `Opens` and `Provides`, plus `ModulePackagesAttribute` and `ModuleMainClassAttribute`
- [Annotation Attributes](./classfile-attributes/04-annotation-attributes.md) - the runtime-visible/invisible annotation, parameter-annotation and type-annotation attributes and `AnnotationDefaultAttribute`
- [Source, Debug and Marker Attributes](./classfile-attributes/05-source-and-debug-attributes.md) - `SourceFile`, `SourceDebugExtension`, `LineNumberTable`, `LocalVariableTable`, `LocalVariableTypeTable`, `ConstantValue`, `Signature`, `Deprecated`, `Synthetic`
- [Structure and Nesting Attributes](./classfile-attributes/06-structure-and-nesting-attributes.md) - `InnerClasses`, `EnclosingMethod`, `NestHost`, `NestMembers`, `Record`, `PermittedSubclasses`, `Exceptions`, `MethodParameters`
- [Bootstrap Method and Stack Map Attributes](./classfile-attributes/07-bootstrap-and-stackmap.md) - `BootstrapMethodsAttribute` with `BootstrapMethod`, and `StackMapTable`

## Design

- [Attribute Model Design](../design/classfile-attributes/01-attribute-model-design.md) - how the annotated field-order model, name dispatch, constant pool injection and derived instruction list fit together
- [Design index](../design/classfile-attributes.md)
