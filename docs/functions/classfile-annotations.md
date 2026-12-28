# Annotations

The `annotate4j.classfile.structure.annotation` package is the model of the annotation structures a
class file stores: the declaration annotation (`Annotation` with its `ElementValuePair` list), the
tagged element-value union (`ElementValue` plus the five inheritors selected by the `tag` byte),
parameter annotations (`ParameterAnnotation`) and type annotations (`TypeAnnotation` with a
`TypePath`). Every structure is a plain annotated class read by the generic loader: fields declare
their order with `@FieldOrder(index = …)` and counts declare the size of the list that follows them
with `@ContainerSize(fieldName = …)`. Two dispatch points are decoupled from the reader through
`HasInheritor`: `ElementValue.getInheritor()` maps the annotation `tag` character to the concrete
element-value class, and `TargetTypeAndInfo.getInheritor()` in the `target` sub-package maps the
`targetType` byte to one of the ten `target_info` structures. The package also holds the
project's own `EntrySize` annotation, which marks a class whose entries occupy more than one
position in a container list — the mechanism the constant pool uses for `CONSTANT_Long_info` and
`CONSTANT_Double_info`. The attribute classes that hold these structures
(`RuntimeVisibleAnnotationsAttribute`, `RuntimeInvisibleTypeAnnotationsAttribute`,
`AnnotationDefaultAttribute`, …) belong to the class file attributes module.

## Documents

- [Annotation Structures](./classfile-annotations/01-annotation-structures.md) - `Annotation`, `ElementValuePair`, `ParameterAnnotation` and how annotation attributes list them
- [Element Values](./classfile-annotations/02-element-values.md) - the `tag`-driven `ElementValue` union and its five inheritors
- [Type Annotations](./classfile-annotations/03-type-annotations.md) - `TypeAnnotation`, `TypePath` and `Path`
- [Type Annotation Targets](./classfile-annotations/04-type-annotation-targets.md) - the `targetType` table and the `target_info` structures
- [EntrySize Annotation](./classfile-annotations/05-entry-size-annotation.md) - `@EntrySize` for container entries that occupy several positions

## Design

- [Annotation Model Design](../design/classfile-annotations/01-annotation-model-design.md) - how the annotated field-order model, the two `HasInheritor` dispatch tables and the count-driven lists fit together
- [Design index](../design/classfile-annotations.md)
