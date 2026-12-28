# Type Annotation Targets Function

## Description

The `annotate4j.classfile.structure.annotation.target` sub-package models the `target_info` of a
type annotation. A type annotation starts with a `targetType` byte and the rest of the structure
depends on that byte: `TargetTypeAndInfo` reads the byte and resolves the concrete class through
`HasInheritor`, and each of the ten subclasses adds the fields of its own kind — an index, an
offset pair, a counted table, or nothing at all.

## Key Features

### `TargetTypeAndInfo` — the dispatch table

`TargetTypeAndInfo` declares `targetType` (field order 1, a `byte`) and implements
`HasInheritor<TargetTypeAndInfo>`:

```java
@Override
public Class<? extends TargetTypeAndInfo> getInheritor() throws InheritorNotFoundException {
```

The static map keys on the `Byte` value of `targetType`:

| `targetType` | class |
| --- | --- |
| `0x00`, `0x01` | `TypeParameterTarget` |
| `0x10` | `SupertypeTarget` |
| `0x11`, `0x12` | `TypeParameterBoundTarget` |
| `0x13`, `0x14`, `0x15` | `EmptyTarget` |
| `0x16` | `FormalParameterTarget` |
| `0x17` | `ThrowsTarget` |
| `0x40`, `0x41` | `LocalvarTarget` |
| `0x42` | `CatchTarget` |
| `0x43`, `0x44`, `0x45`, `0x46` | `OffsetTarget` |
| `0x47`, `0x48`, `0x49`, `0x4A`, `0x4B` | `TypeArgumentTarget` |

A `targetType` outside the table throws `InheritorNotFoundException` carrying the class name and
the byte value. `getInheritors()` returns the map values.

### The target_info shapes

Each subclass continues the field order after the inherited `targetType` (index 1):

- **`TypeParameterTarget`** — `typeParameterIndex` (field order 2, `byte`).
- **`SupertypeTarget`** — `supertypeIndex` (field order 2, `short`).
- **`TypeParameterBoundTarget`** — `typeParameterIndex` (field order 2, `byte`) and `boundIndex`
  (field order 3, `byte`).
- **`EmptyTarget`** — no fields of its own; the structure is the `targetType` byte alone.
- **`FormalParameterTarget`** — `formalParameterIndex` (field order 2, `byte`).
- **`ThrowsTarget`** — `throwsTypeIndex` (field order 2, `short`).
- **`LocalvarTarget`** — `tableLength` (field order 2, `short`) and `tables` (field order 3,
  `@ContainerSize(fieldName = "tableLength")`, type `List<Table>`).
- **`CatchTarget`** — `exceptionTableIndex` (field order 2, `short`).
- **`OffsetTarget`** — `offset` (field order 2, `short`).
- **`TypeArgumentTarget`** — `offset` (field order 2, `short`) and `typeArgumentIndex` (field
  order 3, `byte`).

All of them expose a getter and a setter for every field (`getTypeParameterIndex()`,
`getSupertypeIndex()`, `getBoundIndex()`, `getFormalParameterIndex()`, `getThrowsTypeIndex()`,
`getTableLength()` / `getTables()`, `getExceptionTableIndex()`, `getOffset()`,
`getTypeArgumentIndex()`).

### `Table`

One row of a `LocalvarTarget`: `startPc` (field order 1), `length` (field order 2) and `index`
(field order 3), all `short`, with `getStartPc()`, `getLength()`, `getIndex()` and setters.

## Related Documentation

### Technical Details
- [Annotation Model Design](../../design/classfile-annotations/01-annotation-model-design.md) - why dispatch lives in a `HasInheritor` method and how the table is built

### Source Files
- `src/main/java/annotate4j/classfile/structure/annotation/target/TargetTypeAndInfo.java` - the base class and the `targetType` table
- `src/main/java/annotate4j/classfile/structure/annotation/target/TypeParameterTarget.java` - type parameter declaration target
- `src/main/java/annotate4j/classfile/structure/annotation/target/TypeParameterBoundTarget.java` - type parameter bound target
- `src/main/java/annotate4j/classfile/structure/annotation/target/SupertypeTarget.java` - supertype target
- `src/main/java/annotate4j/classfile/structure/annotation/target/EmptyTarget.java` - target with no extra fields
- `src/main/java/annotate4j/classfile/structure/annotation/target/FormalParameterTarget.java` - formal parameter target
- `src/main/java/annotate4j/classfile/structure/annotation/target/ThrowsTarget.java` - throws clause target
- `src/main/java/annotate4j/classfile/structure/annotation/target/LocalvarTarget.java` - local variable target with its counted table
- `src/main/java/annotate4j/classfile/structure/annotation/target/Table.java` - one row of a local variable target
- `src/main/java/annotate4j/classfile/structure/annotation/target/CatchTarget.java` - exception table target
- `src/main/java/annotate4j/classfile/structure/annotation/target/OffsetTarget.java` - offset target
- `src/main/java/annotate4j/classfile/structure/annotation/target/TypeArgumentTarget.java` - offset plus type argument index

### Related Functions
- [Type Annotations](./03-type-annotations.md) - `TypeAnnotation.targetTypeAndInfo` is the field these structures are read into
- [Element Values](./02-element-values.md) - the other `HasInheritor` dispatch in this module

## Implementation Notes

The map is `Map<Byte, Class<? extends TargetTypeAndInfo>>` keyed by boxed `Byte`, so the `byte`
field is autoboxed on lookup and several `targetType` values share one class. Several classes carry
a doubled trailing semicolon on their field declaration (`supertypeIndex;;`, `exceptionTableIndex;;`,
`boundIndex;;`); it is harmless and does not change the structure.

The fields of these classes are deliberately excluded from the constant pool index validation rule:
`annotate4j.classfile.validation.rule.PoolIndexRule` lists
`annotate4j.classfile.structure.annotation.target.ThrowsTarget.throwsTypeIndex`,
`…SupertypeTarget.supertypeIndex`, `…CatchTarget.exceptionTableIndex`,
`…TypeArgumentTarget.typeArgumentIndex`, `…TypeParameterTarget.typeParameterIndex`,
`…TypeParameterBoundTarget.typeParameterIndex`, `…TypeParameterBoundTarget.boundIndex` and
`…FormalParameterTarget.formalParameterIndex` in its `NOT_POOL_FIELDS` set, because their names
end in "Index" but they do not address the constant pool.
