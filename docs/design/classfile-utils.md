# Class File Utilities Design

The design of the `annotate4j.classfile.utils` package: the grammar-driven readers that find
and replace the class names inside descriptors and signatures, and the decisions shared by
them — a text the grammar cannot read is refused with `Optional.empty()` rather than answered
with an empty result, and neither reader judges a text against the site it belongs to.

## Documents

- [Grammar Readers Design](./classfile-utils/01-grammar-readers.md) - `Descriptors` and `Signatures`: their grammars, the one-pass reading and the rename contract
