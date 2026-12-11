# annotate4j-classfile — Project Documentation

> annotate4j-classfile — Java library. Navigation hub for the project documentation map.
> The documentation is part of the project and is maintained together with the code:
> a change that adds or alters a capability must update it in the same commit —
> see [Maintaining This Documentation](#maintaining-this-documentation).

- **Default branch:** `master`

## Repository / Module Map

`README.md` introduces the project: the Java class file format described with the
annotations of annotate4j-core — one object model for every class file version from 48.0
(Java 1.4) through 69.0 (Java 25) and their preview versions, a byte-exact dumper, an
instruction layer and a validator of the rules of the JVM specification.

Build: Maven, single jar module — `pom.xml` declares `groupId` `annotate4j`, `artifactId`
`annotate4j-classfile`, `version` `1.0`, Java release `21` (`maven.compiler.release`),
TestNG `7.9.0` (test scope) and `maven-surefire-plugin` `3.2.5`. The one dependency is
`annotate4j:annotate4j-core:1.0`, a sibling repository that is not published to a remote
repository: build and install it first (`mvn install` in `annotate4j-core`); the CI workflow
`.github/workflows/build.yml` does the same. Tests live under `src/test/java`, the test of
the optional profile `jdk24-differential` under `src/test/java-jdk24`. The shared fixtures
(`Corpus`, `ClassFileFixtures`, `JarFixtures`, `JarComparison`, `SharedPoolFixtures`,
`LoaderWarnings`) and the committed class file fixtures of
`testkit/src/main/resources/classfile` are packaged in the
`annotate4j:annotate4j-classfile-testkit:1.0` jar, built from the nested `testkit/`
project (`testkit/pom.xml`) and used in test scope. The corpus itself —
seven test-scoped Maven Central artifacts, sources compiled when the tests run and two
synthesized files — is described in [Test Corpus](./design/02-test-corpus.md).

Java packages (all under the `annotate4j.classfile` root package):

- `annotate4j.classfile` (root) — `ClassFileDescriptor`, the `StructureDescriptor` of the
  class file format: pairs the loader with the dumper.
  Files: `src/main/java/annotate4j/classfile/ClassFileDescriptor.java`.
- `annotate4j.classfile.loader` — loading machinery: `EntrySizeSupportLoader` (reads a
  `ClassFile`, keeps the constant pool indexed by its positions and checks the boundary of
  every attribute), `OperationListLoader` (derives the instruction list of a `code[]`
  array), `ClassFileLoader` (a loader over a file name, with a `main`).
  Files: `src/main/java/annotate4j/classfile/loader/`.
- `annotate4j.classfile.dump` — `EntrySizeDumpBuilder`, the `DumpBuilder` that writes a
  loaded `ClassFile` back, placeholders of the constant pool skipped.
  Files: `src/main/java/annotate4j/classfile/dump/`.
- `annotate4j.classfile.structure` — the model, one class per structure of chapter 4 of the
  JVM specification: `ClassFile`, `Field`, `Method`, `InnerClass`, `ExceptionTable`,
  `LineNumberTable`, `LocalVariableTable`, `LocalVariableTypeTable`, the interfaces
  `HasAttributeList` and `HasDescriptorIndex`.
  Files: `src/main/java/annotate4j/classfile/structure/`.
  - `.structure.attribute` — the base `Attribute` and the classes of the predefined
    attributes (`CodeAttribute`, `ModuleAttribute`, `RecordAttribute`,
    `BootstrapMethodsAttribute`, the annotation attributes, ...), `UnknownAttribute` for
    every name the specification does not define, and the rows of the tables
    (`BootstrapMethod`, `InnerClass`, `Parameter`, `RecordComponentInfo`,
    `.attribute.module.Requires`, `.attribute.module.Exports`, `.attribute.module.Opens`,
    `.attribute.module.Provides`).
    Files: `src/main/java/annotate4j/classfile/structure/attribute/`.
  - `.structure.constantpool` — `ConstantPoolItem` and one class per tag of the constant
    pool (`Utf8Info`, `ClassInfo`, `NameAndTypeInfo`, `StringInfo`, the `...RefInfo`
    references, `MethodHandleInfo`, `MethodTypeInfo`, `DynamicInfo`, `InvokeDynamicInfo`,
    `ModuleInfo`, `PackageInfo`, the numeric constants).
    Files: `src/main/java/annotate4j/classfile/structure/constantpool/`.
  - `.structure.annotation` — `Annotation`, `TypeAnnotation`, their element values
    (`ElementValue`, `ConstValueIndex`, `ClassInfoIndex`, `EnumConstValue`, `ArrayValue`,
    `AnnotationValue`, `ElementValuePair`), `Path`, and `.annotation.target` with the
    `target_info` classes.
    Files: `src/main/java/annotate4j/classfile/structure/annotation/`.
  - `.structure.stackmapframe` — the seven kinds of `StackMapFrame` and
    `.stackmapframe.vti` with `VerificationTypeInfo` and its nine item classes.
    Files: `src/main/java/annotate4j/classfile/structure/stackmapframe/`.
  - `.structure.operation` — the instruction layer: `Operation` (dispatch by opcode),
    `OperationList` (the derived instruction list of a `Code` attribute) and one class per
    instruction. Not part of the `ClassFile` graph that is read and written.
    Files: `src/main/java/annotate4j/classfile/structure/operation/`.
  - `.structure.types` — `Type`, `ClassType`, `ArrayType` and the primitive types, used by
    the printing of signatures.
    Files: `src/main/java/annotate4j/classfile/structure/types/`.
- `annotate4j.classfile.validation` — the validator of the rules of the specification:
  `ClassFileValidator` (contract), `RuleBasedClassFileValidator` (the rules and one walk),
  `ValidationRule` (the hooks of a rule), `ValidationContext` (safe access to the file and
  the addresses), `Violation` (a finding), `AttributeSite` (the five attribute tables),
  `ClassFileWalker` (the walk); `.validation.rule` holds the 22 rules.
  Files: `src/main/java/annotate4j/classfile/validation/`,
  `src/main/java/annotate4j/classfile/validation/rule/`.
- `annotate4j.classfile.version` — `ClassFileVersion` (a version and what it defines) and
  the `@Since` annotation that marks every structure that appeared after 45.3.
  Files: `src/main/java/annotate4j/classfile/version/`.
- `annotate4j.classfile.utils` — `ModifiedUtf8` (the modified UTF-8 of §4.4.7, decoding and
  encoding), `Descriptors` (the class names inside a descriptor, by the grammar of §4.3),
  `Signatures` (the class names inside a signature, by the grammar of §4.7.9.1),
  `OpcodeMap` (the mnemonics of §6.5), `InstructionWalker` (an independent decoder of `code[]` by the
  length table of §6.5), `ConstantPoolUtils`, and `TypeDecoder` / `TypeListIterator`
  (heuristics for printing types).
  Files: `src/main/java/annotate4j/classfile/utils/`.
- `annotate4j.classfile.space` — the class space: `ClassSpace`, `ClassNode`,
  `ClassFileEntry`, `StoredEntry`; the jar writer of a space; `MultiReleaseManifest`
  (whether the manifest makes the jar multi-release).
  Files: `src/main/java/annotate4j/classfile/space/`.
- `annotate4j.classfile.link` — the reference linker of the renaming mechanism: `Linker`
  (built over a class space, changes nothing), `SiteKind` and `SiteTable` (the
  classification of every index field of the model, checked against its type graph),
  `InstanceWalker` (the walk over a loaded model), `ReferenceSite` and `SiteAddress`
  (a place where an index is stored, and its address), `FileSites` (what the walk found
  in one class file: the sites, the roles of every `Utf8` entry, the consumers of a
  `NameAndType`, the uses of a `String`, the opaque attributes),
  `ExternalDeclarationProvider` with `PlatformExternalDeclarationProvider`,
  `ExternalClass`, `ExternalMember` and `AccessFlags` (the classes the space does not
  hold, read from the platform of the running virtual machine), `RuntimeView` (the files a
  virtual machine may run a multi-release jar with), `Resolver` with `Resolution`,
  `RefKind`, `Invocation` and `Selection` (the lookup of section 5.4.3 and the selection of
  section 5.4.6 in a view), `EntryInfo` with `Supertypes` (what a file declares),
  `MemberKey`, `Declaration` and `LogicalMember` (a member, the file that declares it, and
  a member across the versions of its class), `OverrideRules` with `OverrideContext` (the
  one rule of section 5.4.5, asked of the resolver and of the worlds of a renaming),
  `UsageIndex` with `Usage` and `UsageKind`
  (where a class is named and where a member is used), `LinkSnapshot` with `SiteRef`,
  `ResolutionState`, `SelectionState` and `UsageState` (the state of every reference, to
  compare before and after a renaming).
  Files: `src/main/java/annotate4j/classfile/link/`.
- `annotate4j.classfile.pool` — the editor of the constant pool of one class file:
  `PoolEditor`, the one place where an entry of a pool is changed or added and where an
  index of the model is pointed at another entry, with the invariants of section 4.5 of the
  renaming plan, its indexes of the texts and of the pairs, and its undo log.
  Files: `src/main/java/annotate4j/classfile/pool/`.
- `annotate4j.classfile.rename` — the renaming mechanism itself: `Renamer` (the requests
  `renameClass`/`renamePackage`, `check()` and `apply()`), `RenameOptions`,
  `RenameReport` with `RenameChange`, `RenameProblem` (a problem of the renaming: code,
  severity, message, location), and behind them `Request`/`Requests`/`ClassRenames` (the
  set of requests resolved into the final names), `BinaryNames` and `LookedUpByName` (the
  rules of a new name), `EditPlan`, `FilePlan`, `Texts`, `InnerNames` and `VirtualPool`
  (the plan of a set over the files), `Hierarchy` with `PackageChange` (the relations
  that depend on packages, before and after), `Rehearsal` (the final state linked on
  copies before the first change), `StringConstants` (the constants that spell an old
  name) and `ResourceWarnings` (what is left outside the class files), and
  `RenameOracles` (the oracles of a renaming over the jar written: the validator, the
  stale types, the references inside the jar, the bytes, the virtual machine, the state of
  the references), and — for the members — `Members`/`MemberRenames` (the resolution of
  the member requests into the final names and the checks of the plan),
  `Families` (the closure of the override and of the selection of the specification),
  `Lambdas` (the bootstrap methods of the lambdas and of the records) and the member
  requests `renameMethod`/`renameField`/`renameRecordComponent` on the `Renamer`.
  Files: `src/main/java/annotate4j/classfile/rename/`.
- `annotate4j.classfile.handler` — the command line tools: `ImageSweep` (the round-trip
  sweep of the acceptance run over class files) with `InstructionCheck`, `RenameSweep`
  (the acceptance run of the renaming plan over jars) and `ProblemKinds`, `ClassHandler`,
  `JarHandler`, `StubGenerator`.
  Files: `src/main/java/annotate4j/classfile/handler/`.
- `annotate4j.classfile.worker` — `Worker<ClassFile, ...>` implementations that print a
  loaded model (`PrintMethodSignatureWorker`, `OpcodeWorker`, ...), applied by
  `ClassHandler` and `JarHandler`.
  Files: `src/main/java/annotate4j/classfile/worker/`.

**Entry points:**

- `annotate4j.classfile.ClassFileDescriptor` — `getLoader(InputStream)` followed by
  `load()` reads a class file of any version into a `ClassFile`; `getDumpBuilder(OutputStream)`
  followed by `dump(Object)` writes it back byte for byte.
- `annotate4j.classfile.validation.RuleBasedClassFileValidator.validate(ClassFile)` — the
  rules of the JVM specification over a loaded model, as a list of `Violation`.
- `annotate4j.classfile.handler.ImageSweep` — the command line round-trip sweep over the
  image of the running JDK, a directory or an archive (see `README.md`).
- `annotate4j.classfile.space.ClassSpace.load(Path)` — a jar, a directory or a class file
  as one space of nodes and entries, where the classes see each other.
- `annotate4j.classfile.handler.RenameSweep roundtrip` — the command line acceptance run
  of the renaming plan: load, write, compare, over any set of jars;
  `RenameSweep classes [--adapt-strings]` renames every ordinary class of every jar,
  writes the jar and asks the oracles of the renaming of it; `RenameSweep members
  [--adapt-strings]` and `RenameSweep families [--adapt-strings]` rename the members and
  the families of every jar the same way.
- `annotate4j.classfile.pool.PoolEditor(ClassFile, FileSites)` — the editor of the constant
  pool of one class file, created with what the linker found in the file.
- `annotate4j.classfile.rename.Renamer` — `new Renamer(space, options)`, the requests
  `renameClass`/`renamePackage`/`renameMethod`/`renameField`/`renameRecordComponent`,
  then `check()` (nothing changes) and `apply()` (all or nothing): the renaming mechanism
  over a class space; `families()` says what the space holds as the families of the
  specification, and `expectedState()` the state of every reference a renaming expects.
- `annotate4j.classfile.rename.RenameOracles` — what is asked of the jar a renaming wrote:
  `baseline` and `state` with `newViolations`, `staleTypes`, `referencesOutside`,
  `redumpDifferences`, `initializationFailures`, `expectedState` with
  `postLinkDifferences`.

## Function Documentation

- [Class File Loading and Dumping](./functions/01-class-file-loading-and-dumping.md) - read a class file of versions 48.0–69.0 into the model and write it back byte for byte
- [Instruction Layer](./functions/02-instruction-layer.md) - the derived instruction list of a `code[]` array, with the offset and the length of every instruction
- [Validator](./functions/03-validator.md) - the 22 rules of the JVM specification over a loaded class file, with the address of every violation
- [Class Space and Jar Writing](./functions/04-class-space-and-jar-writing.md) - a set of class files as one space of nodes and entries, and the space written back as a jar
- [Rename Sweep](./functions/05-rename-sweep.md) - the command line acceptance run of the renaming plan: modes, summary, exit codes
- [Renaming](./functions/06-renaming.md) - rename a class, a package, a method, a field, an element of an annotation or a component of a record consistently over every class file of a space: the requests, the families, the check, the application that is all or nothing

## Technical Design Documents

- [One Model for Every Version](./design/01-one-model-for-every-version.md) - the model-superset, the `@Since` metadata, the lenient loader and the separate validator
- [Test Corpus](./design/02-test-corpus.md) - the sources of the corpus, the oracles that check the model and how they run in CI
- [Class Space and Jar Writer](./design/03-class-space-and-jar-writer.md) - nodes and entries over the model, the all-or-nothing loading
- [Renaming](./design/06-renaming.md) - the renaming mechanism: the texts it rewrites (the modified UTF-8 of the constant pool, where a class name stands in a descriptor and in a signature), the `Renamer` with its requests, and the edit plan that is built before the first mutation and applied all or nothing
- [Reference Linker](./design/04-reference-linker.md) - the layer of the renaming mechanism that knows where every name is written and what every reference means: the classification of the index fields of the model, the sites of a class file, the roles of the entries of its pool, the external declarations of the platform, the resolution of a member reference and the selection of an invocation in the runtime views of a multi-release jar, the index of the uses and the snapshot the renaming compares
- [Pool Editor](./design/05-pool-editor.md) - the layer of the renaming mechanism that changes a constant pool: the operations of `PoolEditor`, the invariants it keeps after every one, the roles and the indexes it follows, the limit of 65 534 positions, and the undo log that makes a sequence of edits all or nothing

---

## Maintaining This Documentation

This documentation must evolve with the code. When your change adds a user-facing
capability, materially changes behavior or architecture, or renames/moves/deletes source
files, update the affected documents **in the same commit**. Follow:

- [update-documents.md](./update-documents.md) — when a change requires a doc update,
  templates, quality checklist;
- [project-conventions.md](./project-conventions.md) — project-specific rules: source
  path style, area tags, ground-truth rules.

In short:

- New capability → new or updated doc in `functions/` (+ a navigation link above).
- Architecture/design change → update `design/`.
- Renames/moves/deletions → fix every cited path (search the docs for the old path).
- Bump `*Last updated:*` in every file you touch.

The checkable part of the rules runs with the tests: `DocumentationTest`
(`src/test/java/annotate4j/classfile/tests/docs/DocumentationTest.java`) checks the
layout of the docs root, the links, the cited paths, the navigation of this hub, the rule
table of the validator against the rules of the code, and compiles and runs the Java
examples of `README.md` and `docs/functions/`.

> **Provenance:** the initial map was written at commit `643f82b` and verified against the
> sources on 2026-12-07; the package `space` and `RenameSweep` came with the first stage of
> the renaming plan (`classfile-rename-plan/stage-1-class-space-and-jar.md`) on the same
> day, the texts of its second stage — the encoding of `ModifiedUtf8`, `Descriptors`
> and `Signatures` (`classfile-rename-plan/stage-2-texts.md`) — with that stage, and the
> reference linker of its third stage — the package `link`
> (`classfile-rename-plan/stage-3-linker.md`) — and the pool editor of its fourth stage —
> the package `pool` (`classfile-rename-plan/stage-4-pool-editor.md`) — with those stages,
> the `Renamer` with the plan of a set of requests of its fifth stage
> (`classfile-rename-plan/stage-5-class-rename.md`) with that stage, the renaming of the
> members, the families, the elements of the annotations, the components of the records
> and the modes `members` and `families` of the tool with its sixth stage
> (`classfile-rename-plan/stage-6-member-rename.md`), and the final form of the map, the
> report of the tool and the CI job of the acceptance run with its seventh stage
> (`classfile-rename-plan/stage-7-completion.md`). Since then the map is
> maintained manually together with the code.

*Last updated: 2026-12-11*
*Areas: annotate4j-classfile*
