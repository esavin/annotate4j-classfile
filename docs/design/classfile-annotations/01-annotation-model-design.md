# Annotation Model Design

## Overview

The annotation package contains no reader code. Every structure is a declarative class: the
inherited generic loader reads the fields of a class in the order declared by `@FieldOrder(index = …)`
and sizes a list by the value of an earlier field named in `@ContainerSize(fieldName = …)`. What the
package adds on top of those annotations is two polymorphic dispatch points — one keyed by a `tag`
character, one by a `targetType` byte — and one project-specific annotation, `@EntrySize`, that
extends the same declarative style to container entries occupying more than one position.

## Architecture / Components

### Declarative structure classes

**File:** `src/main/java/annotate4j/classfile/structure/annotation/Annotation.java`

**Purpose:** the root shape of the package: a type index, a count, and the counted list of pairs.

**API / Interface:**

```java
    @FieldOrder(index = 1)
    private short typeIndex;

    @FieldOrder(index = 2)
    private short elementValuePairsCount;

    @FieldOrder(index = 3)
    @ContainerSize(fieldName = "elementValuePairsCount")
    private List<ElementValuePair> elementValuePairList;
```

The same rhythm — a count field followed by a list whose `@ContainerSize` names it — repeats in
`ParameterAnnotation` (`annotationsCount` / `annotationList`), `TypeAnnotation`
(`elementValuePairsCount` / `elementValuePairList`), `ArrayValue` (`valuesCount` / `values`) and
`TypePath` (`pathLength` / `pathList`). `ElementValuePair`, `Path`, `Table` and the small target
classes add only scalar fields at higher indexes.

### Tag dispatch for element values

**File:** `src/main/java/annotate4j/classfile/structure/annotation/ElementValue.java`

**Purpose:** reads the leading `tag` byte and names the concrete element-value class.

**API / Interface:**

```java
public class ElementValue implements HasInheritor<ElementValue> {
    private static final Map<String, Class<? extends ElementValue>> m = new HashMap<String, Class<? extends ElementValue>>();

    @FieldOrder(index = 1)
    private byte tag;

    @Override
    public Class<? extends ElementValue> getInheritor() throws InheritorNotFoundException {
```

The table holds string labels (`"const_value_index"`, `"enum_const_value"`, `"class_info_index"`,
`"annotation_value"`, `"array_value"`); `getInheritor()` derives the label from the tag character
comparisons and looks it up, throwing `InheritorNotFoundException(this.getClass().getName(), String.valueOf(tag))`
for anything else.

### Target dispatch for type annotations

**File:** `src/main/java/annotate4j/classfile/structure/annotation/target/TargetTypeAndInfo.java`

**Purpose:** reads the leading `targetType` byte and names the concrete `target_info` class.

**API / Interface:**

```java
    @FieldOrder(index = 1)
    private byte targetType;

    @Override
    public Class<? extends TargetTypeAndInfo> getInheritor() throws InheritorNotFoundException {

        Class<? extends TargetTypeAndInfo> clazz = m.get(targetType);
```

Here the table is keyed directly by the byte value (`Map<Byte, Class<? extends TargetTypeAndInfo>>`),
because the key is numeric; the base class keeps the `targetType` field and every subclass continues
the field order at index 2.

### Container entries of more than one position

**File:** `src/main/java/annotate4j/classfile/structure/annotation/EntrySize.java`

**Purpose:** lets a model class declare that its list entry occupies several positions.

**API / Interface:**

```java
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE})
public @interface EntrySize {
    int value();
    int index();
```

The two hooks that honour it live outside this package: `EntrySizeSupportLoader.addListElement`
stores the entry at `index()` and `null` placeholders elsewhere in the range, and
`EntrySizeDumpBuilder.writeListElement` skips the placeholders again.

## Design Decisions

- **Dispatch in the base class, not in the reader.** Both unions expose `HasInheritor.getInheritor()`
  (plus `getInheritors()`, which returns the table values so the reader can discover the candidates).
  The mapping from a discriminant value to a class therefore sits next to the fields it selects and
  the generic loader stays free of annotation-specific knowledge.
- **Field order continues across the inheritance boundary.** `ElementValue.tag` and
  `TargetTypeAndInfo.targetType` are both field order 1, and every subclass starts at 2, so a
  subclass is a complete structure rather than a fragment: the discriminant is read once by the base
  class before the switch.
- **String keys for the tag table, numeric keys for the target table.** The element-value tag is a
  character, so a character-to-label-to-class double indirection reads naturally and the labels
  match the shape names; the target type is a byte, so it is used as the key directly.
- **Unknown discriminants are errors.** Both `getInheritor()` implementations throw
  `InheritorNotFoundException` with the class name and the offending value, so a byte or character
  that names no known shape is reported instead of being read as some default structure.
- **Placeholders instead of compaction for multi-position entries.** `@EntrySize` keeps one list
  element per position (the loader returns `entrySize.value()` as the number of positions consumed),
  so the constant pool list indexes line up with the indexes a class file refers to. The dump side
  recovers the original bytes by skipping exactly the positions a neighbouring entry's range covers.
- **Container counts are resolved by field name.** `@ContainerSize(fieldName = "…")` ties a list to
  the count field by its Java name as a string, which is why the count/list pair names in these
  classes are stable and consistent per shape.

## Source Files

- `src/main/java/annotate4j/classfile/structure/annotation/Annotation.java` - the annotation shape and the count/list pattern
- `src/main/java/annotate4j/classfile/structure/annotation/ElementValue.java` - tag dispatch for element values
- `src/main/java/annotate4j/classfile/structure/annotation/AnnotationValue.java` - nested annotation element value
- `src/main/java/annotate4j/classfile/structure/annotation/ArrayValue.java` - counted list of element values
- `src/main/java/annotate4j/classfile/structure/annotation/TypeAnnotation.java` - type annotation with target info and type path
- `src/main/java/annotate4j/classfile/structure/annotation/target/TargetTypeAndInfo.java` - target type dispatch
- `src/main/java/annotate4j/classfile/structure/annotation/EntrySize.java` - multi-position container entry annotation
- `src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java` - read-side handling of `@EntrySize`
- `src/main/java/annotate4j/classfile/dump/EntrySizeDumpBuilder.java` - write-side handling of `@EntrySize`

## Related Documentation

- [Annotation Model](../../functions/classfile-annotations/01-annotation-structures.md) - the same shape seen from the model's users
- [Annotations Module](../classfile-annotations.md) - the module index
- [Version Rules](../../functions/classfile-validation/04-version-rules.md) - what depends on a structure being present at all
