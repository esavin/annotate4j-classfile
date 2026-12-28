# Type Descriptor Dispatch Function

## Description

`Type` is the entry point of the type model and the base class of every type representation in
the package. When a descriptor string (a field descriptor or a single method-descriptor
parameter) is handed to the loader together with a `Type` instance, the base class reads the
leading descriptor character and then asks `getInheritor()` which concrete class should read the
rest. Callers therefore never choose a type class themselves: they load `Type` and get a
`BooleanType`, `ClassType`, `ArrayType`, and so on back from the loader.

The base class also defines the naming contract of the whole package through
`getTypeName()`, whose default answer is `"Type not defined"`; each subclass overrides it with
the Java source spelling of its type.

## Key Features

- Reads the descriptor character into `typeDescritor` (`@FieldOrder(index = 1)`,
  `@ContainerSize(value = 1)`).
- Maps ten descriptor characters to concrete subclasses of `Type`.
- Throws `InheritorNotFoundException` when a descriptor character has no entry in the table.
- Publishes the whole table through `getInheritors()`, the collection the core loader and
  validators walk.

## Related Documentation

### Technical Details
- [Type Model Design](../../design/classfile-types/01-type-model-design.md) - design overview

### Source Files
- src/main/java/annotate4j/classfile/structure/types/Type.java - the root class and its
  descriptor table

### Related Functions
- [Primitive Types](./02-primitive-types.md) - the eight single-character inheritors
- [Reference Types](./03-reference-types.md) - `ClassType` and `ArrayType`
- [Type Lists](./04-type-lists.md) - the container that holds a sequence of `Type`

## Implementation Notes

The lookup table is the static map `m`, filled in a static initializer:

```java
m.put("[", ArrayType.class);
m.put("Z", BooleanType.class);
m.put("B", ByteType.class);
m.put("C", CharType.class);
m.put("L", ClassType.class);
m.put("D", DoubleType.class);
m.put("F", FloatType.class);
m.put("I", IntType.class);
m.put("J", LongType.class);
m.put("S", ShortType.class);
```

`getInheritor()` returns `m.get(typeDescritor)` and throws
`new InheritorNotFoundException(this.getClass().getName(), typeDescritor)` when the lookup
yields `null`. A void return descriptor is not part of this table: the method model recognises
`"V"` itself and never routes it through `Type`.

The bean-style accessors `getTypeDescritor()` / `setTypeDescritor(String typeDescritor)` keep
the typo of the field name, so callers and serialization use that exact spelling.
