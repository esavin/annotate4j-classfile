# Type Lists Function

## Description

`TypeList` wraps a sequence of `Type` objects and is the structure the method model uses for a
parameter list. Its single field is annotated `@ContainerSize(untilEof = true)`, so the list is
read until the descriptor text runs out: a caller passes only the parameter part of a method
descriptor and receives one `Type` per parameter, each already resolved to its concrete
subclass. The list is iterated with `getTypeList()` and each element is named with
`getTypeName()`.

## Key Features

- `private List<Type> typeList` with `@FieldOrder(index = 1)` and `@ContainerSize(untilEof = true)`.
- Reads an unlimited number of `Type` entries — no count field precedes the list.
- Exposes the list through `getTypeList()` / `setTypeList(List<Type> typeList)`.

## Related Documentation

### Technical Details
- [Type Model Design](../../design/classfile-types/01-type-model-design.md) - design overview

### Source Files
- src/main/java/annotate4j/classfile/structure/types/TypeList.java - the read-until-end list

### Related Functions
- [Type Descriptor Dispatch](./01-type-descriptor-dispatch.md) - how each list element is resolved to a subclass
- [Reference Types](./03-reference-types.md) - the recursive forms a single entry may expand into

## Implementation Notes

```java
@FieldOrder(index = 1)
@ContainerSize(untilEof = true)
private List<Type> typeList;
```

The class is consumed by `Method.getTypeList(String descriptor)` in
`src/main/java/annotate4j/classfile/structure/Method.java`, which builds an
`InputStreamLoader` over the descriptor bytes with a `TypeList` instance and returns the loaded
`TypeList`, logging at `Level.FINE` and returning `null` when reading raises
`FieldReadException`. `Method.toString()` iterates the result to print
`<typeName> param<index>` entries, so the order of the list is the parameter order.
