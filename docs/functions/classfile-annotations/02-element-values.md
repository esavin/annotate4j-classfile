# Element Values Function

## Description

An `element_value` of an annotation is a tagged union: the leading `tag` byte says which of five
shapes follows. `ElementValue` is the shared base class that reads that tag and resolves the
concrete class through `HasInheritor`, and each inheritor adds the fields of its own shape. The
same union is reused everywhere an element value appears — as the value of an
`ElementValuePair`, as an element of an `ArrayValue`, and as the default value of
`AnnotationDefaultAttribute`.

## Key Features

### Tag dispatch (`ElementValue`)

`ElementValue` declares `tag` (field order 1, a `byte`) and implements
`HasInheritor<ElementValue>`:

```java
@Override
public Class<? extends ElementValue> getInheritor() throws InheritorNotFoundException {
```

The mapping, as the class states it:

| `tag` | shape name | concrete class |
| --- | --- | --- |
| `'B'`, `'C'`, `'D'`, `'F'`, `'I'`, `'J'`, `'S'`, `'Z'`, `'s'` | `const_value_index` | `ConstValueIndex` |
| `'e'` | `enum_const_value` | `EnumConstValue` |
| `'c'` | `class_info_index` | `ClassInfoIndex` |
| `'@'` | `annotation_value` | `AnnotationValue` |
| `'['` | `array_value` | `ArrayValue` |

Any other tag throws `InheritorNotFoundException` built from the class name and the tag character,
so an unknown element tag is a managed read failure rather than a silent misread.
`getInheritors()` returns the values of the static map that holds the five classes.

### The five shapes

- **`ConstValueIndex`** — `constValueIndex` (field order 2, `short`) with
  `getConstValueIndex()` / `setConstValueIndex(short)`. Covers the primitive and `String`/`s`
  constants: the value is a index into the constant pool.
- **`EnumConstValue`** — `typeNameIndex` (field order 2) and `constNameIndex` (field order 3), both
  `short`, with `getTypeNameIndex()` / `getConstNameIndex()` and setters.
- **`ClassInfoIndex`** — `classInfoIndex` (field order 2, `short`) with `getClassInfoIndex()` /
  `setClassInfoIndex(short)`; the index of a `CONSTANT_Utf8_info` holding a return descriptor.
- **`AnnotationValue`** — `annotationValue` (field order 2, type `Annotation`) with
  `getAnnotationValue()` / `setAnnotationValue(Annotation)`; this is how an annotation nests inside
  an annotation.
- **`ArrayValue`** — `valuesCount` (field order 2, `short`) and `values` (field order 3,
  `@ContainerSize(fieldName = "valuesCount")`, type `List<ElementValue>`). The element type is the
  polymorphic base `ElementValue` again, so every array element resolves through the same tag
  dispatch — nested arrays included.

Every inheritor keeps the inherited `tag` at field order 1 and starts its own fields at index 2,
which is what makes the tag byte select the class before the rest of the shape is read.

## Related Documentation

### Technical Details
- [Annotation Model Design](../../design/classfile-annotations/01-annotation-model-design.md) - the tag-table dispatch and why it lives in the base class

### Source Files
- `src/main/java/annotate4j/classfile/structure/annotation/ElementValue.java` - the base class with the tag dispatch
- `src/main/java/annotate4j/classfile/structure/annotation/ConstValueIndex.java` - constant pool index value
- `src/main/java/annotate4j/classfile/structure/annotation/EnumConstValue.java` - enum type and constant name indexes
- `src/main/java/annotate4j/classfile/structure/annotation/ClassInfoIndex.java` - class info index value
- `src/main/java/annotate4j/classfile/structure/annotation/AnnotationValue.java` - a nested annotation
- `src/main/java/annotate4j/classfile/structure/annotation/ArrayValue.java` - a counted list of element values

### Related Functions
- [Annotation Structures](./01-annotation-structures.md) - `ElementValuePair.elementValue` is where the union is entered
- [Type Annotation Targets](./04-type-annotation-targets.md) - the second `HasInheritor` table in this package, which dispatches on a byte key instead of a character

## Implementation Notes

The dispatch keys are the string labels of the shape (`"const_value_index"`, `"enum_const_value"`,
`"class_info_index"`, `"annotation_value"`, `"array_value"`) held in a
`Map<String, Class<? extends ElementValue>>`; `getInheritor()` computes the label from the tag and
looks it up, while `getInheritors()` exposes the map values. The tag comparisons are made against
character literals (`'B'`, `'s'`, `'e'`, `'c'`, `'@'`, `'['`) on a `byte` field. The class comment
in `ElementValue.java` carries only the author tag — the shape table is expressed in code, not
documented in the source. `AnnotationDefaultAttribute` uses an `ElementValue` field as the single
default value, so a default is read through exactly the same dispatch as any other element value.
