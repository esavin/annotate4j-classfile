# EntrySize Annotation Function

## Description

`EntrySize` is an annotation the project applies to its own model classes to declare that an entry
occupies more than one position in a container list. Its intended use is the constant pool, where
`CONSTANT_Long_info` and `CONSTANT_Double_info` fill two slots: the entry annotated with
`@EntrySize` is stored at its declared position and the other positions of its range hold `null`
placeholders, so the list keeps one element per position and its indexes stay aligned with the
indexes a class file refers to.

## Key Features

- **`@EntrySize(value = …, index = …)`** — `@Retention(RetentionPolicy.RUNTIME)`,
  `@Target({ElementType.TYPE})`, declared in `annotate4j.classfile.structure.annotation`.
  - `int value()` — the size of the entry in container positions.
  - `int index()` — the relative position, counted from 1, of the annotated entry inside its own
    range. The type's own documentation requires `value` to be greater than or equal to `index`.
- **The only user in the model:** `EightByteNumberInfo` in the constant pool package is annotated
  `@EntrySize(value = 2, index = 1)`, so the entry itself takes the first of its two positions and
  the second is a `null` placeholder.
- **Read side:** `annotate4j.classfile.loader.EntrySizeSupportLoader` overrides
  `addListElement(Field, List, Object)`; it looks the annotation up with
  `AnnotationHelper.getClassAnnotationOrNull(element.getClass(), EntrySize.class)` and, when the
  annotation is present and `entrySize.value() >= entrySize.index()`, adds one list element per
  position — the element itself at `entrySize.index()` and `null` everywhere else in the range —
  returning `entrySize.value()` as the number of positions consumed. Without the annotation it adds
  the element once and consumes one position.
- **Write side:** `annotate4j.classfile.dump.EntrySizeDumpBuilder` overrides
  `writeListElement(Field, List, int)` to skip placeholder positions, so the dump writes exactly
  the bytes the entry occupies. Its `isPlaceholder(List, int)` / `coveredByEntry(List, int, int)`
  helpers walk from the placeholder to the nearest non-`null` entry in both directions and ask
  whether that entry's `@EntrySize` range covers the index — an uncovered `null` is an ordinary
  element and keeps the default null handling.

## Related Documentation

### Technical Details
- [Annotation Model Design](../../design/classfile-annotations/01-annotation-model-design.md) - how the annotation-driven container sizing relates to `@ContainerSize`

### Source Files
- `src/main/java/annotate4j/classfile/structure/annotation/EntrySize.java` - the annotation declaration
- `src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java` - the read-side handling of the occupied positions
- `src/main/java/annotate4j/classfile/dump/EntrySizeDumpBuilder.java` - the write-side skipping of placeholders
- `src/main/java/annotate4j/classfile/structure/constantpool/EightByteNumberInfo.java` - the annotated two-position entry

### Related Functions
- [Annotation Structures](./01-annotation-structures.md) - the class file annotation model this annotation is shipped beside

## Implementation Notes

Both hooks guard against a nonsensical declaration with the same condition
`entrySize.value() >= entrySize.index()`: the loader falls back to a single position when it does
not hold, and `coveredByEntry` returns `false`. The dump-side helpers examine both directions
because the entry may sit before its placeholders (`@EntrySize(value = 2, index = 1)`) or between
them (`@EntrySize(value = 3, index = 2)`). `EntrySizeSupportLoader` uses `AnnotationHelper` from
`annotate4j.core.bin.utils`, the same reflection helper the generic loader relies on. The annotation
is only meaningful for elements of a list; applying it to a standalone structure has no effect.
The class comment references JSR-202 section 4.4.5 (the `CONSTANT_Long_info` and
`CONSTANT_Double_info` structures) as the reason the mechanism exists.
