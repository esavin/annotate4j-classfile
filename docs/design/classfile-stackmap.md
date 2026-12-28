# Stack Map Frames Design

The `annotate4j.classfile.structure.stackmapframe` package is the model of the `StackMapTable`
attribute's contents: a `StackMapFrame` hierarchy that reads one verification frame from its
`frameType` byte, and a `VerificationTypeInfo` hierarchy in the `vti` sub-package that reads one
local or stack slot from its `tag` byte. Both hierarchies are dispatch-on-first-byte structures
built the same way as the rest of the class file model — an annotated base class implementing
`HasInheritor`, one subclass per shape, and the generic field-order reader of `annotate4j.core`
doing the actual byte reading. Nothing in the package resolves constant pool indices or validates
frame contents; it records what the class file says.

## Documents

- [Stack Map Model Design](./classfile-stackmap/01-stack-map-model.md) - the two dispatch hierarchies, the derived offset/count accessors and the annotated field order
