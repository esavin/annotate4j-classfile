# Reference Types Function

## Description

Two subclasses of `Type` read the non-primitive descriptor forms. `ClassType` handles `L…;`:
it reads the internal class name into `className` and reports the dotted Java name. `ArrayType`
handles `[`: it reads a nested `Type` at the next field position, which makes arrays
self-recursive — `[[I` becomes an `ArrayType` whose `arrayType` is another `ArrayType` whose
`arrayType` is an `IntType` — and reports the element name followed by `"[]"` for each level.

## Key Features

- `ClassType` reads `className` with `@FieldOrder(index = 2)` and `@StringTerminator((byte) ';')`,
  so the trailing `;` of the descriptor is consumed by the reader.
- `ClassType.getTypeName()` returns `className.replaceAll("/", ".")`, converting the internal
  `/`-separated form to the Java source form.
- `ArrayType` holds a single `Type arrayType` with `@FieldOrder(index = 2)`.
- `ArrayType.getTypeName()` returns `arrayType.getTypeName() + "[]"`, so nesting depth becomes
  the number of bracket pairs.

## Related Documentation

### Technical Details
- [Type Model Design](../../design/classfile-types/01-type-model-design.md) - design overview

### Source Files
- src/main/java/annotate4j/classfile/structure/types/ClassType.java - the `L…;` form
- src/main/java/annotate4j/classfile/structure/types/ArrayType.java - the `[` form and the nested type

### Related Functions
- [Type Descriptor Dispatch](./01-type-descriptor-dispatch.md) - the table that selects these classes
- [Primitive Types](./02-primitive-types.md) - the element types an array recurses down to

## Implementation Notes

```java
package docs.examples;

import annotate4j.classfile.structure.types.Type;
import annotate4j.core.bin.annotation.FieldOrder;
import annotate4j.core.bin.annotation.StringTerminator;

public class CustomClassType extends Type {

    @FieldOrder(index = 2)
    @StringTerminator((byte) ';')
    private String className;

    @Override
    public String getTypeName() {
        return className.replaceAll("/", ".");
    }

    public String getClassName() {
        return className;
    }

    public void setClassName(String className) {
        this.className = className;
    }
}
```

and

```java
package docs.examples;

import annotate4j.classfile.structure.types.Type;
import annotate4j.core.bin.annotation.FieldOrder;

public class CustomArrayType extends Type {

    @FieldOrder(index = 2)
    private Type arrayType;

    @Override
    public String getTypeName() {
        return arrayType.getTypeName() + "[]";
    }

    public Type getArrayType() {
        return arrayType;
    }

    public void setArrayType(Type arrayType) {
        this.arrayType = arrayType;
    }
}
```

Both fields are index 2 because index 1 is the descriptor character inherited from `Type`; the
generic loader reads both classes as a continuation of the same object. `CustomArrayType.getTypeName()`
assumes `arrayType` has been populated, so an array whose element type failed to read is not
guarded here.
