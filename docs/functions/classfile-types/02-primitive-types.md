# Primitive Types Function

## Description

The eight primitive descriptor characters each have a dedicated one-purpose subclass of `Type`.
They declare no fields of their own — the descriptor character has already been consumed by the
base class — and exist to answer `getTypeName()` with the Java keyword for the primitive. The
loader selects them through the `Type` descriptor table, so a caller loading a field descriptor
such as `I` receives an `IntType` whose `getTypeName()` is `"int"`.

## Key Features

- One class per primitive descriptor character, all extending `Type`.
- Each class overrides only `getTypeName()`; the read behavior is inherited unchanged.
- `Z` → `BooleanType` → `boolean`, `B` → `ByteType` → `byte`, `C` → `CharType` → `char`,
  `D` → `DoubleType` → `double`, `F` → `FloatType` → `float`, `I` → `IntType` → `int`,
  `J` → `LongType` → `long`, `S` → `ShortType` → `short`.

## Related Documentation

### Technical Details
- [Type Model Design](../../design/classfile-types/01-type-model-design.md) - design overview

### Source Files
- src/main/java/annotate4j/classfile/structure/types/BooleanType.java - `"boolean"`
- src/main/java/annotate4j/classfile/structure/types/ByteType.java - `"byte"`
- src/main/java/annotate4j/classfile/structure/types/CharType.java - `"char"`
- src/main/java/annotate4j/classfile/structure/types/DoubleType.java - `"double"`
- src/main/java/annotate4j/classfile/structure/types/FloatType.java - `"float"`
- src/main/java/annotate4j/classfile/structure/types/IntType.java - `"int"`
- src/main/java/annotate4j/classfile/structure/types/LongType.java - `"long"`
- src/main/java/annotate4j/classfile/structure/types/ShortType.java - `"short"`

### Related Functions
- [Type Descriptor Dispatch](./01-type-descriptor-dispatch.md) - the table that selects these classes

## Implementation Notes

Every primitive class has the same shape:

```java
package docs.examples;

import annotate4j.classfile.structure.types.Type;

public class CustomPrimitiveType extends Type {

    @Override
    public String getTypeName() {
        return "int";
    }
}
```

Because no field is declared, the descriptor character remains available through the inherited
`getTypeDescritor()`.
