# Bootstrap Method and Stack Map Attributes Function

## Description

The two attributes that support `invokedynamic` and verification: `BootstrapMethodsAttribute`
holds the bootstrap method table that a dynamic call site points into, and `StackMapTable` holds
the verification type frames of a method body. Both are a count followed by a list of structures
from another package of the model, and both arrived with Java 7 and Java 6 class files
respectively.

## Key Features

### `BootstrapMethodsAttribute` (`"BootstrapMethods"`, `@Since(major = 51)`)

- `numBootstrapMethods` (3) and `List<BootstrapMethod> bootstrapMethods` (4,
  `@ContainerSize(fieldName = "numBootstrapMethods")`); accessors `getNumBootstrapMethods()` and
  `getBootstrapMethods()`.
- Each `BootstrapMethod` (`src/main/java/annotate4j/classfile/structure/attribute/BootstrapMethod.java`)
  reads `bootstrapMethodRef` (1), `numBootstrapArguments` (2) and `List<Short> bootstrapArguments`
  (3, `@ContainerSize(fieldName = "numBootstrapArguments")`) — the method handle index and the
  static argument indices of one bootstrap method.

### `StackMapTable` (`"StackMapTable"`, `@Since(major = 50)`)

- `entriesCount` (3) and `List<StackMapFrame> stackMapFrameList` (4,
  `@ContainerSize(fieldName = "entriesCount")`); accessors `getEntriesCount()` and
  `getStackMapFrameList()`.
- The class is named `StackMapTable`, without the `Attribute` suffix the other classes of the
  package use, but it extends `Attribute` and is the class the `"StackMapTable"` table entry
  selects.
- The frames themselves are `StackMapFrame` objects of the
  `annotate4j.classfile.structure.stackmapframe` package.

## Related Documentation

### Technical Details
- [Attribute Model Design](../../design/classfile-attributes/01-attribute-model-design.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/attribute/BootstrapMethodsAttribute.java` - the bootstrap method table
- `src/main/java/annotate4j/classfile/structure/attribute/BootstrapMethod.java` - one bootstrap method with its argument indices
- `src/main/java/annotate4j/classfile/structure/attribute/StackMapTable.java` - the stack map frame table

### Related Functions
- [Attribute Dispatch and Unknown Attributes](./01-attribute-dispatch.md) - the `"BootstrapMethods"` and `"StackMapTable"` table entries
- [Code Attribute](./02-code-attribute.md) - the method body attribute that carries a `StackMapTable`

## Implementation Notes

Both attributes keep their references as raw `short` constant pool indices (`bootstrapMethodRef`,
`bootstrapArguments`, and the indices of the `StackMapFrame` entries); they do not resolve them
against the constant pool. The `@Since` tag on each class — `major = 51` for
`BootstrapMethodsAttribute`, `major = 50` for `StackMapTable` — is what the version check of the
class file model reads to decide whether a class file of a given version may contain the structure.
