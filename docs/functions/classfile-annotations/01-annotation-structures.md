# Annotation Structures Function

## Description

The declaration-annotation structures: one annotation as the class file stores it (the type of the
annotation plus the list of named element-value pairs), the pair itself, and the wrapper that holds
the annotations of every method parameter. They are the payload of the annotation attributes —
`RuntimeVisibleAnnotationsAttribute`, `RuntimeInvisibleAnnotationsAttribute` and
`RuntimeVisibleParameterAnnotationsAttribute` / `RuntimeInvisibleParameterAnnotationsAttribute` —
and they are read as ordinary annotated field-order classes without any custom reader code.

## Key Features

### `Annotation`

The class file form of an annotation: `typeIndex` (field order 1), `elementValuePairsCount`
(field order 2) and `elementValuePairList` (field order 3, `@ContainerSize(fieldName =
"elementValuePairsCount")`). Accessors: `getTypeIndex()`, `getElementValuePairsCount()`,
`getElementValuePairList()` and the matching setters.

- `typeIndex` is the constant pool index of the annotation type (`CONSTANT_Utf8_info` in the
  descriptor form), left unresolved by this package.
- `Annotation` is referenced from `ElementValuePair.elementValue` and from
  `AnnotationValue.annotationValue`, so an annotation can nest inside itself.

### `ElementValuePair`

One `element_value_pair`: `elementNameIndex` (field order 1) then `elementValue` (field order 2, of
the polymorphic `ElementValue` type). Accessors `getElementNameIndex()` / `setElementNameIndex(...)`
and `getElementValue()` / `setElementValue(ElementValue)`.

The declared type of the second field is the base class `ElementValue`, so the tag byte read there
selects the concrete element-value class (see [Element Values](./02-element-values.md)).

### `ParameterAnnotation`

The annotations of a single method parameter: `annotationsCount` (field order 1) and
`annotationList` (field order 2, `@ContainerSize(fieldName = "annotationsCount")`, type
`List<Annotation>`). Accessors `getAnnotationsCount()` / `getAnnotationList()`.

The parameter annotations attribute holds one `ParameterAnnotation` per parameter; the package
itself holds only this single-parameter wrapper.

## Related Documentation

### Technical Details
- [Annotation Model Design](../../design/classfile-annotations/01-annotation-model-design.md) - how the count fields drive the list sizes and the reader dispatch

### Source Files
- `src/main/java/annotate4j/classfile/structure/annotation/Annotation.java` - the annotation structure
- `src/main/java/annotate4j/classfile/structure/annotation/ElementValuePair.java` - name index plus element value
- `src/main/java/annotate4j/classfile/structure/annotation/ParameterAnnotation.java` - the annotations of one parameter

### Related Functions
- [Element Values](./02-element-values.md) - the tagged union the `elementValue` field resolves to
- [Type Annotations](./03-type-annotations.md) - `TypeAnnotation` repeats the same type-index and element-value-pair layout with target information in front

## Implementation Notes

Every count field is a `short` here (`elementValuePairsCount`, `annotationsCount`). The list field
names must match the string passed to `@ContainerSize(fieldName = …)` exactly; renaming a field
without renaming the string would make the count unresolvable. The annotations
`@FieldOrder` and `@ContainerSize` themselves come from `annotate4j.core.bin.annotation`, which is
not part of this repository; the reader that interprets them is likewise outside these sources. The attribute classes that own the count of annotations
(`annotationsCount` in `RuntimeVisibleAnnotationsAttribute`, `parametersCount` in
`RuntimeVisibleParameterAnnotationsAttribute`) live in the class file attributes module and are
documented there.
