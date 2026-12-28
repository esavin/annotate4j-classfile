# Module Attributes Function

## Description

The attributes that describe a Java module: `ModuleAttribute` is the body of a `module-info.class`
— the module's name, flags, version, and its `requires`, `exports`, `opens`, `uses` and `provides`
tables — while `ModulePackagesAttribute` and `ModuleMainClassAttribute` carry the packages of the
module and the class a launcher starts in. All three appear in class file version 53 and above
(`@Since(major = 53)`) and are reached through the `"Module"`, `"ModulePackages"` and
`"ModuleMainClass"` entries of the attribute table.

## Key Features

### `ModuleAttribute` (`"Module"`)

- **Header.** `moduleNameIndex` (3), `moduleFlags` (4) and `moduleVersionIndex` (5), read before any
  table; exposed as `getModuleNameIndex()`, `getModuleFlags()` and `getModuleVersionIndex()` with
  matching setters.
- **`requires` table.** `requiresCount` (6) and `List<Requires> requires` (7,
  `@ContainerSize(fieldName = "requiresCount")`). Each `Requires`
  (`src/main/java/annotate4j/classfile/structure/attribute/module/Requires.java`) reads
  `requiresIndex`, `requiresFlags` and `requiresVersionIndex`.
- **`exports` table.** `exportsCount` (8) and `List<Exports> exports` (9). Each `Exports` reads
  `exportsIndex`, `exportsFlags`, `exportsToCount` and `List<Short> exportsToIndex` (sized by
  `exportsToCount`).
- **`opens` table.** `opensCount` (10) and `List<Opens> opens` (11). Each `Opens` reads
  `opensIndex`, `opensFlags`, `opensToCount` and `List<Short> opensToIndex`.
- **`uses` table.** `usesCount` (12) and `List<Short> usesIndex` (13) — a plain list of constant
  pool indices, with no per-row structure.
- **`provides` table.** `providesCount` (14) and `List<Provides> provides` (15). Each `Provides`
  reads `providesIndex`, `providesWithCount` and `List<Short> providesWithIndex` — the row shape the
  source describes as `provides_index`, `provides_with_count` and `provides_with_index[]`.

### `ModulePackagesAttribute` (`"ModulePackages"`)

- `packageCount` (3) and `List<Short> packageIndex` (4, `@ContainerSize(fieldName =
  "packageCount")`); accessors `getPackageCount()` and `getPackageIndex()`.

### `ModuleMainClassAttribute` (`"ModuleMainClass"`)

- A single `mainClassIndex` (3); accessors `getMainClassIndex()` and `setMainClassIndex(short)`.

## Related Documentation

### Technical Details
- [Attribute Model Design](../../design/classfile-attributes/01-attribute-model-design.md) - design overview

### Source Files
- `src/main/java/annotate4j/classfile/structure/attribute/ModuleAttribute.java` - the module attribute and its five tables
- `src/main/java/annotate4j/classfile/structure/attribute/module/Requires.java` - a `requires` row
- `src/main/java/annotate4j/classfile/structure/attribute/module/Exports.java` - an `exports` row with its `exports_to_index[]`
- `src/main/java/annotate4j/classfile/structure/attribute/module/Opens.java` - an `opens` row with its `opens_to_index[]`
- `src/main/java/annotate4j/classfile/structure/attribute/module/Provides.java` - a `provides` row with its `provides_with_index[]`
- `src/main/java/annotate4j/classfile/structure/attribute/ModulePackagesAttribute.java` - the packages of the module
- `src/main/java/annotate4j/classfile/structure/attribute/ModuleMainClassAttribute.java` - the main class of the module

### Related Functions
- [Attribute Dispatch and Unknown Attributes](./01-attribute-dispatch.md) - how the three names are resolved to these classes
- [Structure and Nesting Attributes](./06-structure-and-nesting-attributes.md) - the other attributes added by later class file versions

## Implementation Notes

Every field of the `module` sub-package classes is a plain `short` or `List<Short>`, so these rows
hold constant pool indices rather than resolved references; resolving them is the reader's job.
Attributes that the specification leaves undefined in a `module-info.class` — the source names
`ModuleTarget`, `ModuleHashes` and `ModuleResolution` as examples — are not modelled here and are
read into `UnknownAttribute`, which keeps their bytes intact.
