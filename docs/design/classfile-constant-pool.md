# Class File Constant Pool Design

The `annotate4j.classfile.structure.constantpool` package models the `constant_pool` table of a class
file as one Java class per `CONSTANT_*_info` structure. The design has three parts: the `tag`-driven
dispatch that lets the generic binary reader instantiate the entry a file actually contains, the
annotated field-order model that describes the layout of each structure, and the back-reference to
the pool that lets an entry resolve the indices of its operands. `LongInfo` and `DoubleInfo` add the
one structural exception of the table — they occupy two pool positions — declared with `@EntrySize`
and honoured by the reader.

## Documents

- [Constant Pool Model Design](./classfile-constant-pool/01-constant-pool-model-design.md) - tagged dispatch through `HasInheritor`, the annotated structure model, two-position entries and pool-index resolution
