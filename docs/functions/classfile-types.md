# Class File Types

The `annotate4j.classfile.structure.types` package is the small type system that turns the
JVM descriptor characters found in `field` and `method` descriptors into an object tree with a
readable Java source name. `Type` is the root: it reads the leading descriptor character into
the field `typeDescritor` and, through `HasInheritor`, selects the concrete subclass for it —
`ArrayType` for `[`, `BooleanType` for `Z`, `ByteType` for `B`, `CharType` for `C`,
`ClassType` for `L`, `DoubleType` for `D`, `FloatType` for `F`, `IntType` for `I`,
`LongType` for `J` and `ShortType` for `S`. The subclasses carry the rest of the descriptor:
`ArrayType` holds a nested `Type` (so `[[I` recurses into arrays of arrays) and `ClassType`
reads an internal class name up to `;`. Every type exposes `getTypeName()`, which the field and
method structures use to print human-readable declarations. `TypeList` wraps a
`List<Type>` that is read until the end of the descriptor, and is the structure the method
model uses for a parameter list. The classes are plain annotated model objects read by the
generic loader (`@FieldOrder`, `@ContainerSize`, `@StringTerminator`); nothing in this package
parses bytes itself.

## Documents

- [Type Descriptor Dispatch](./classfile-types/01-type-descriptor-dispatch.md) - the `Type` root class, its descriptor table and the `HasInheritor` contract
- [Primitive Types](./classfile-types/02-primitive-types.md) - the eight primitive subclasses and their `getTypeName()` names
- [Reference Types](./classfile-types/03-reference-types.md) - `ClassType` and `ArrayType`, the recursive reference form of a descriptor
- [Type Lists](./classfile-types/04-type-lists.md) - `TypeList`, the read-until-end list of `Type` used for method parameters

## Design

- [Type Model Design](../design/classfile-types/01-type-model-design.md) - how descriptor dispatch, nested array types and the read-until-end list fit together
- [Design index](../design/classfile-types.md)
