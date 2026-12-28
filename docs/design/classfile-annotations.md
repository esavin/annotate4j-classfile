# Annotations Design

The design of the `annotate4j.classfile.structure.annotation` package: the declarative field-order
model shared by every annotation structure, the two `HasInheritor` dispatch tables (the element-value
`tag` table and the type-annotation `targetType` table), how `@ContainerSize` ties a list to the
count field that sizes it, and how `@EntrySize` lets a container entry occupy more than one position
while keeping the list indexes aligned with the class file.

## Documents

- [Annotation Model Design](./classfile-annotations/01-annotation-model-design.md) - the declarative shapes, both dispatch tables and the multi-position container entry mechanism
