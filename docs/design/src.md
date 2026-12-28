# Entry Points and Version Model Design

Design documentation for the parts of `annotate4j-classfile` that are not one focused structure
package: the `StructureDescriptor` of a `.class` file and the loader/dumper pair behind it, the
root of the object model those two read and write, and the version model (`ClassFileVersion`
and `@Since`) that the model and the validator date every structure with.

## Documents

- [Loader and Dumper Architecture](./src/01-loader-and-dumper-architecture.md) - the descriptor, the `@EntrySize` hooks, the attribute boundary check and the root structure model
- [Version Model](./src/02-version-model.md) - `ClassFileVersion`, the `@Since` metadata and the preview window
