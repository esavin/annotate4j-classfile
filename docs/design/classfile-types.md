# Class File Types Design

Design notes for the `annotate4j.classfile.structure.types` module: the `Type` class hierarchy
that maps JVM descriptor characters to model objects, and the `TypeList` container that reads a
whole method parameter list.

## Documents

- [Type Model Design](./classfile-types/01-type-model-design.md) - the descriptor-character dispatch table, the subclass hierarchy and the read-until-end list
