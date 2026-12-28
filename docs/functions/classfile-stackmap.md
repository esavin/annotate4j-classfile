# Stack Map Frames

The `annotate4j.classfile.structure.stackmapframe` package is the model of the verification frames
carried by the `StackMapTable` attribute. Every frame starts with the same byte — `frameType` —
read by the base class `StackMapFrame`, whose `getInheritor()` maps that byte's numeric range onto
one of seven concrete frame shapes (`SameFrame`, `SameLocals1StackItem`,
`SameLocals1StackItemExtended`, `ChopFrame`, `SameFrameExtended`, `AppendFrame`, `FullFrame`);
every shape exposes the same `getOffsetDelta()` accessor, computed from `frameType` for the compact
forms and read from an explicit `offsetDelta` field for the extended ones. The values a frame holds
are `VerificationTypeInfo` objects of the `vti` sub-package: the base class reads a `tag` byte and
dispatches through `getInheritor()` to one of the nine `Item*` classes (`ItemTop`, `ItemInteger`,
`ItemFloat`, `ItemDouble`, `ItemLong`, `ItemNull`, `ItemUninitializedThis`, `ItemObject`,
`ItemUninitialized`), of which only `ItemObject` (a `constantPoolIndex`) and `ItemUninitialized`
(an `offset`) carry extra data. Like the rest of the class file model, the frames and the
verification type items are plain annotated structures — fields declared with `@FieldOrder` and,
where a frame holds a variable number of `VerificationTypeInfo`, sized with `@ContainerSize` from a
count derived from an already read field.

## Documents

- [Stack Map Frames](./classfile-stackmap/01-stack-map-frames.md) - `StackMapFrame`, the `frameType` range dispatch and the seven concrete frame shapes
- [Verification Type Information](./classfile-stackmap/02-verification-type-info.md) - `VerificationTypeInfo`, the `tag` dispatch and the nine `Item*` classes

## Design

- [Stack Map Model Design](../design/classfile-stackmap/01-stack-map-model.md) - how the two dispatch hierarchies, the derived offset/count accessors and the annotated field order fit together
- [Design index](../design/classfile-stackmap.md)
