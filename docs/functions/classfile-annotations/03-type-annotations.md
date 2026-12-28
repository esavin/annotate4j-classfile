# Type Annotations Function

## Description

A `type_annotation` is an annotation plus two pieces of information the declaration annotation does
not carry: where in the type it applies, and the chain of steps that leads there. `TypeAnnotation`
holds both, `TypePath` is the counted list of steps, and `Path` is a single step. These are the
structures returned by `RuntimeVisibleTypeAnnotationsAttribute` and
`RuntimeInvisibleTypeAnnotationsAttribute`.

## Key Features

### `TypeAnnotation`

The type annotation structure, in field order:

1. `targetTypeAndInfo` — a `TargetTypeAndInfo` reference; the reader dispatches on its `targetType`
   byte to the concrete `target_info` class (see
   [Type Annotation Targets](./04-type-annotation-targets.md)).
2. `typePath` — the `TypePath` of the annotation.
3. `typeIndex` — a `short`, the constant pool index of the annotation type.
4. `elementValuePairsCount` — a `short`.
5. `elementValuePairList` — `List<ElementValuePair>`, sized by
   `@ContainerSize(fieldName = "elementValuePairsCount")`.

Accessors: `getTargetTypeAndInfo()` / `setTargetTypeAndInfo(TargetTypeAndInfo)`,
`getTypePath()` / `setTypePath(TypePath)`, `getTypeIndex()` / `setTypeIndex(short)`,
`getElementValuePairsCount()` / `setElementValuePairsCount(short)`, and
`getElementValuePairList()` / `setElementValuePairList(List<ElementValuePair>)`.

The fields from `typeIndex` on are the same shape as in the declaration `Annotation` — only the two
type-specific fields in front of them differ, and the count and list field names match `Annotation`
exactly.

### `TypePath`

The `type_path` structure: `pathLength` (field order 1, a `byte`) and `pathList` (field order 2,
`@ContainerSize(fieldName = "pathLength")`, type `List<Path>`). Accessors `getPathLength()` /
`setPathLength(byte)` and `getPathList()` / `setPathList(List<Path>)`.

### `Path`

One `type_path` step: two `byte` fields, named as the specification names them —
`type_path_kind` (field order 1) and `type_argument_index` (field order 2), with accessors
`getType_path_kind()` / `setType_path_kind(byte)` and `getType_argument_index()` /
`setType_argument_index(byte)`.

## Related Documentation

### Technical Details
- [Annotation Model Design](../../design/classfile-annotations/01-annotation-model-design.md) - the field-order model and the dispatch of the nested target structure

### Source Files
- `src/main/java/annotate4j/classfile/structure/annotation/TypeAnnotation.java` - the type annotation structure
- `src/main/java/annotate4j/classfile/structure/annotation/TypePath.java` - the counted list of path steps
- `src/main/java/annotate4j/classfile/structure/annotation/Path.java` - one path step

### Related Functions
- [Type Annotation Targets](./04-type-annotation-targets.md) - the `target_info` structure `targetTypeAndInfo` resolves to
- [Annotation Structures](./01-annotation-structures.md) - `Annotation`, the declaration-side counterpart sharing the type-index and pair-list layout

## Implementation Notes

`Path` is the only class in the package whose field names are written with underscores
(`type_path_kind`, `type_argument_index`) and therefore the only one whose accessors carry
underscores as well; the other structures use camelCase field names. The type-annotation attributes
themselves (`numAnnotations` and `List<TypeAnnotation> annotations`) live in the class file
attributes module. `TypeAnnotation` and `TypePath` carry no class comment; the intended reading is
the field order alone.
