# Annotation Attributes Function

## Description

The attributes that store annotations in the class file: the runtime-visible and runtime-invisible
annotation pairs (on declarations, on method parameters, and on types), and
`AnnotationDefaultAttribute` for the default value of an annotation method. Each is a thin holder —
a count followed by a list of annotation structures from the `annotate4j.classfile.structure.annotation`
package — and each table entry is selected by its attribute name in the constant pool.

## Key Features

### Declaration annotations

- **`RuntimeVisibleAnnotationsAttribute`** (`"RuntimeVisibleAnnotations"`): `annotationsCount` (3)
  and `List<Annotation> annotationList` (4, `@ContainerSize(fieldName = "annotationsCount")`);
  accessors `getAnnotationsCount()` and `getAnnotationList()`.
- **`RuntimeInvisibleAnnotationsAttribute`** (`"RuntimeInvisibleAnnotations"`): the same shape —
  `annotationsCount` and `annotationList`.
- Both are `@Since(major = 49)`.

### Parameter annotations

- **`RuntimeVisibleParameterAnnotationsAttribute`** (`"RuntimeVisibleParameterAnnotations"`) and
  **`RuntimeInvisibleParameterAnnotationsAttribute`** (`"RuntimeInvisibleParameterAnnotations"`):
  `parametersCount` is a **`byte`** (field order 3), followed by
  `List<ParameterAnnotation> parameterAnnotationList` (4, `@ContainerSize(fieldName =
  "parametersCount")`); accessors `getParametersCount()` and `getParameterAnnotationList()`. Both
  are `@Since(major = 49)`.

### Type annotations

- **`RuntimeVisibleTypeAnnotationsAttribute`** (`"RuntimeVisibleTypeAnnotations"`) and
  **`RuntimeInvisibleTypeAnnotationsAttribute`** (`"RuntimeInvisibleTypeAnnotations"`):
  `numAnnotations` (3) and `List<TypeAnnotation> annotations` (4,
  `@ContainerSize(fieldName = "numAnnotations")`); accessors `getNumAnnotations()` and
  `getAnnotations()`. Both are `@Since(major = 52)`.

### Annotation default

- **`AnnotationDefaultAttribute`** (`"AnnotationDefault"`, `@Since(major = 49)`): a single
  `ElementValue defaultValue` (3) with `getDefaultValue()` / `setDefaultValue(ElementValue)`.

## Related Documentation

### Technical Details
- [Attribute Model Design](../../design/classfile-attributes/01-attribute-model-design.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/attribute/RuntimeVisibleAnnotationsAttribute.java` - the runtime-visible declaration annotations
- `src/main/java/annotate4j/classfile/structure/attribute/RuntimeInvisibleAnnotationsAttribute.java` - the runtime-invisible declaration annotations
- `src/main/java/annotate4j/classfile/structure/attribute/RuntimeVisibleParameterAnnotationsAttribute.java` - the runtime-visible parameter annotations
- `src/main/java/annotate4j/classfile/structure/attribute/RuntimeInvisibleParameterAnnotationsAttribute.java` - the runtime-invisible parameter annotations
- `src/main/java/annotate4j/classfile/structure/attribute/RuntimeVisibleTypeAnnotationsAttribute.java` - the runtime-visible type annotations
- `src/main/java/annotate4j/classfile/structure/attribute/RuntimeInvisibleTypeAnnotationsAttribute.java` - the runtime-invisible type annotations
- `src/main/java/annotate4j/classfile/structure/attribute/AnnotationDefaultAttribute.java` - the default value of an annotation method

### Related Functions
- [Attribute Dispatch and Unknown Attributes](./01-attribute-dispatch.md) - the six attribute names and their table entries

## Implementation Notes

The naming of the count and list fields is not uniform across the family: the declaration
annotations use `annotationsCount` / `annotationList`, the type annotations use `numAnnotations` /
`annotations`, and the parameter annotations use a `byte` `parametersCount` /
`parameterAnnotationList`. The annotation structures themselves live in
`annotate4j.classfile.structure.annotation` (`Annotation`, `ParameterAnnotation`, `TypeAnnotation`,
`ElementValue`) and are documented with that module.
