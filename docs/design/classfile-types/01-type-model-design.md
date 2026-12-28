# Type Model Design

## Overview

The module is a tiny descriptor-driven type system built on the project's annotated-model loader.
A descriptor string is never parsed by hand inside this package: the class field order, string
terminators and container sizes are declared as annotations, and the shape of the object graph
is decided by a character-keyed dispatch table. The result is a `Type` object tree that can name
itself in Java source syntax (`getTypeName()`).

## Architecture / Components

### Type — root and dispatch table

**File:** src/main/java/annotate4j/classfile/structure/types/Type.java
**Purpose:** reads the leading descriptor character and selects the concrete subclass that reads
the remainder.

**API / Interface:**

```java
public class Type implements HasInheritor<Type> {

    private final static Map<String, Class<? extends Type>> m = new HashMap<String, Class<? extends Type>>();
    ...
    @FieldOrder(index = 1)
    @ContainerSize(value = 1)
    private String typeDescritor;

    @Override
    public Class<? extends Type> getInheritor() throws InheritorNotFoundException {
```

### Primitive leaves

**File:** src/main/java/annotate4j/classfile/structure/types/BooleanType.java (and
`ByteType.java`, `CharType.java`, `DoubleType.java`, `FloatType.java`, `IntType.java`,
`LongType.java`, `ShortType.java` in the same directory)
**Purpose:** contribute no fields; they only answer `getTypeName()` with the Java keyword for
their primitive.

**API / Interface:**

```java
public class BooleanType extends Type {

    @Override
    public String getTypeName() {
        return "boolean";
    }
}
```

### Reference forms

**File:** src/main/java/annotate4j/classfile/structure/types/ClassType.java
**Purpose:** reads the class name of a `L…;` descriptor and normalises it to dotted form.

**API / Interface:**

```java
    @FieldOrder(index = 2)
    @StringTerminator((byte) ';')
    private String className;

    @Override
    public String getTypeName() {
        return className.replaceAll("/", ".");
    }
```

**File:** src/main/java/annotate4j/classfile/structure/types/ArrayType.java
**Purpose:** reads one nested `Type` for a `[` descriptor and appends `"[]"` to its name.

```java
    @FieldOrder(index = 2)
    private Type arrayType;

    @Override
    public String getTypeName() {
        return arrayType.getTypeName() + "[]";
    }
```

### TypeList — parameter lists

**File:** src/main/java/annotate4j/classfile/structure/types/TypeList.java
**Purpose:** the container of a variable-length sequence of `Type`, read until the input runs out.

**API / Interface:**

```java
    @FieldOrder(index = 1)
    @ContainerSize(untilEof = true)
    private List<Type> typeList;
```

## Design Decisions

- **Dispatch instead of parsing.** Choosing the subclass from the descriptor character is
  expressed through `HasInheritor`, the same contract used by the attribute, constant-pool,
  operation and stack-map modules. `getInheritors()` returns the values of the same table, so a
  generic validator walks exactly the classes the reader can produce.
- **Field indices continue across the inheritance boundary.** The subclass payload fields all use
  `@FieldOrder(index = 2)` because index 1 is the inherited descriptor character; this is what
  lets the loader read a `Type` as one recursive object and still consume the whole descriptor.
- **Recursion for arrays.** `ArrayType` holds a `Type` rather than a raw descriptor string, so an
  arbitrary number of `[` characters becomes a chain of `ArrayType` objects and the bracket
  depth falls out of `getTypeName()` naturally.
- **Termination by terminator and by end of input.** `ClassType` ends its name on the `;`
  character via `@StringTerminator`, while `TypeList` is bounded by end of input via
  `@ContainerSize(untilEof = true)`; no count field is stored in either case.
- **Void is not a type.** The table holds no entry for `V`; the method model short-circuits a
  `"V"` return descriptor before calling into this package, and constructors and static
  initialisers print an empty return type.

## Source Files

- src/main/java/annotate4j/classfile/structure/types/Type.java - root class, descriptor table, `getTypeName()` default
- src/main/java/annotate4j/classfile/structure/types/ArrayType.java - recursive array type
- src/main/java/annotate4j/classfile/structure/types/ClassType.java - class type with `;` terminator
- src/main/java/annotate4j/classfile/structure/types/TypeList.java - read-until-end list of types
- src/main/java/annotate4j/classfile/structure/types/BooleanType.java - primitive leaves (`ByteType.java`, `CharType.java`, `DoubleType.java`, `FloatType.java`, `IntType.java`, `LongType.java`, `ShortType.java`)
- src/main/java/annotate4j/classfile/structure/Field.java - `getType(String descriptor)` loads a `Type` and returns its type name
- src/main/java/annotate4j/classfile/structure/Method.java - `getTypeList(String descriptor)` loads a `TypeList` for a parameter list

## Related Documentation

- [classfile-types Functions](../../functions/classfile-types.md) - what the module does from the user's side
- [classfile-types Design Index](../classfile-types.md) - the design index of the module
