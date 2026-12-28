# Structure and Nesting Attributes Function

## Description

The attributes that describe the shape of the class and its declarations beyond the header:
inner and enclosing classes, the nest of a class, records and their components, the permitted
subclasses of a sealed class, the exceptions a method may throw, and the names and flags of a
method's parameters. Most of them are single constant pool indices, one index table, or a table of
small rows; `RecordAttribute` is the one with nested attribute lists.

## Key Features

- **`InnerClassesAttribute`** (`"InnerClasses"`): `classesCount` (3) and
  `List<InnerClass> innerClassList` (4, `@ContainerSize(fieldName = "classesCount")`). `InnerClass`
  is a row class of `annotate4j.classfile.structure`.
- **`EnclosingMethodAttribute`** (`"EnclosingMethod"`, `@Since(major = 49)`): `classIndex` (3) and
  `methodIndex` (4).
- **`NestHostAttribute`** (`"NestHost"`, `@Since(major = 55)`): a single `hostClassIndex` (3).
- **`NestMembersAttribute`** (`"NestMembers"`, `@Since(major = 55)`): `numberOfClasses` (3) and
  `List<Short> classes` (4, `@ContainerSize(fieldName = "numberOfClasses")`).
- **`PermittedSubclassesAttribute`** (`"PermittedSubclasses"`, `@Since(major = 61)`):
  `numberOfClasses` (3) and `List<Short> classes` (4).
- **`RecordAttribute`** (`"Record"`, `@Since(major = 60)`): `componentsCount` (3) and
  `List<RecordComponentInfo> components` (4, `@ContainerSize(fieldName = "componentsCount")`). Each
  `RecordComponentInfo` reads `nameIndex` (1), `descriptorIndex` (2), `attributesCount` (3) and
  `List<Attribute> attributes` (4, `@ContainerSize(fieldName = "attributesCount")`) — annotations on
  a record component are ordinary attributes inside that list.
- **`ExceptionsAttribute`** (`"Exceptions"`): `exceptionsCount` (3) and `short[]
  exceptionIndexTable` (4, `@ContainerSize(fieldName = "exceptionsCount")`) — an array rather than a
  list.
- **`MethodParametersAttribute`** (`"MethodParameters"`, `@Since(major = 52)`): `parametersCount`
  is a **`byte`** (3) and `List<Parameter> parameters` (4, `@ContainerSize(fieldName =
  "parametersCount")`). Each `Parameter` reads `nameIndex` (1) and `accessFlags` (2).

## Related Documentation

### Technical Details
- [Attribute Model Design](../../design/classfile-attributes/01-attribute-model-design.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/attribute/InnerClassesAttribute.java` - the inner class table
- `src/main/java/annotate4j/classfile/structure/attribute/EnclosingMethodAttribute.java` - the enclosing class and method indices
- `src/main/java/annotate4j/classfile/structure/attribute/NestHostAttribute.java` - the nest host index
- `src/main/java/annotate4j/classfile/structure/attribute/NestMembersAttribute.java` - the nest member indices
- `src/main/java/annotate4j/classfile/structure/attribute/PermittedSubclassesAttribute.java` - the permitted subclass indices
- `src/main/java/annotate4j/classfile/structure/attribute/RecordAttribute.java` - the record component table
- `src/main/java/annotate4j/classfile/structure/attribute/RecordComponentInfo.java` - one record component with its attributes
- `src/main/java/annotate4j/classfile/structure/attribute/ExceptionsAttribute.java` - the declared exception indices
- `src/main/java/annotate4j/classfile/structure/attribute/MethodParametersAttribute.java` - the method parameter table
- `src/main/java/annotate4j/classfile/structure/attribute/Parameter.java` - one method parameter

### Related Functions
- [Attribute Dispatch and Unknown Attributes](./01-attribute-dispatch.md) - the dispatch that reads the attributes inside a `RecordComponentInfo`
- [Module Attributes](./03-module-attributes.md) - the other attributes that arrive with later class file versions

## Implementation Notes

`RecordComponentInfo` declares its `attributes` list with `@ContainerSize(fieldName =
"attributesCount")` but, unlike `CodeAttribute`'s nested attribute list, it carries no
`@Inject(fieldName = "constantPoolList")` in the source, so the constant pool is not pushed into it
from this field. `ExceptionsAttribute` is the only attribute of the package that stores its
variable-length part in a `short[]` (`exceptionIndexTable`) rather than in a `List`.
