# Project Conventions — annotate4j-classfile

> Per-project rules for maintaining the documentation in `docs/`. The generic methodology
> (when to update, templates, quality checklist) lives in
> [`./update-documents.md`](./update-documents.md). Read both files before updating the docs.

## Identity
- **Project name:** annotate4j-classfile
- **Default branch:** master
- **Language:** Java
- **Layout:** Maven jar `pom.xml` (`io.github.esavin:annotate4j-classfile`), plus the nested
  `testkit/` Maven project (`testkit/pom.xml`, `io.github.esavin:annotate4j-classfile-testkit:1.0`)
  holding the shared corpus fixtures and the committed `classfile` resources, built and
  installed separately (not a reactor `<module>`).
- **Sibling dependency:** annotate4j-core (`io.github.esavin:annotate4j-core:1.0`), a separate
  repository with its own documentation map; the two maps do not include each other.
- **Sibling consumer:** `annotate4j-classfile-manipulator`
  (`io.github.esavin:annotate4j-classfile-manipulator:1.0`), a separate repository that depends
  on this model jar (and on `annotate4j-classfile-testkit` in test scope) for the class
  space, reference linker, pool editor, renaming and `RenameSweep`. Its packages live
  under `annotate4j.classfile.manipulator.*` and are outside this repository's map.

## Stack / language conventions
- **Language:** Java (sources under `src/main/java`, tests under `src/test/java`, the
  test of the optional `jdk24-differential` profile under `src/test/java-jdk24`, the
  shared fixtures under `testkit/src/main/java` and their tests under
  `testkit/src/test/java`; `.java` files).
- **Build:** Maven (`pom.xml` and `testkit/pom.xml`), jar `io.github.esavin:annotate4j-classfile`
  and test-scoped jar `io.github.esavin:annotate4j-classfile-testkit`; tests
  use TestNG. Code under `src/` and `testkit/src/` compiles with `--release 21`; an API of
  a newer JDK belongs to the `jdk24-differential` profile.
- **What the library is:** the Java class file format described with the annotations of
  annotate4j-core — one object model for every class file version from 48.0 to 69.0 and
  the preview files of these releases, a byte-exact dumper, an instruction layer and a
  validator of the rules of the JVM specification, chapter 4.
- **Module / package shape:** one package tree `annotate4j.classfile`:
  - `annotate4j.classfile` — `ClassFileDescriptor`, the pair loader/dumper;
  - `annotate4j.classfile.loader`, `annotate4j.classfile.dump` — reading and writing;
  - `annotate4j.classfile.structure` — the model, with the subpackages `attribute`,
    `constantpool`, `annotation`, `stackmapframe`, `operation` and `types`;
  - `annotate4j.classfile.validation` — the validator and its rules;
  - `annotate4j.classfile.version` — `@Since` and `ClassFileVersion`;
  - `annotate4j.classfile.utils` — modified UTF-8, opcodes, the independent walker;
  - `annotate4j.classfile.handler` — the round-trip command line tool `ImageSweep`.
- **Authoritative rules:** none beyond this file; the repo has a short `README.md` and
  the documentation map in `docs/`.

## Source path style (IMPORTANT)
- Cite source files as paths **relative to the repository root** — exactly as they
  appear in the repository (e.g. `src/main/java/...`, `src/test/java/...`,
  `src/test/java-jdk24/...`, `testkit/src/main/java/...`,
  `testkit/src/main/resources/classfile/...`).
- Never prefix paths with `docs/` or with the name of the folder the repository clone
  lives in: such paths do not resolve.

## Ground truth rules (IMPORTANT)
- The **only** source of truth is the current repository content.
  Do not use prior knowledge about this project — other releases, older versions,
  forks, upstream articles or public documentation — for package names, class/method
  names, option keys, entry points or file paths.
- Every identifier (class, method, field, constant, option key) you mention must have
  been **read from the repository in the current session**; copy signatures and option
  keys **verbatim** (copy-paste, never retype from memory).
- If you cannot verify something in the repository, do not write it — omit it or mark
  it explicitly as unverified in the doc footer.
- What annotate4j-core provides is cited as a dependency (`Loader`, `DumpBuilder`,
  `StructureDescriptor`, the annotations `FieldOrder`, `ContainerSize`, `Inject`), not
  re-documented: its own map is `annotate4j-core/docs/`.

## Area tags
Documents are tagged `*Areas: ...*` by **package / subsystem**. The tags of this project:

- `annotate4j-classfile` — the project as a whole (the hub, the conventions, the corpus);
- `annotate4j.classfile` — the root package: `ClassFileDescriptor`;
- `annotate4j.classfile.loader`, `annotate4j.classfile.dump` — reading and writing;
- `annotate4j.classfile.structure` — the model; a subpackage is named when the document
  is about it alone, e.g. `annotate4j.classfile.structure.operation`;
- `annotate4j.classfile.validation` — the validator and its rules;
- `annotate4j.classfile.version`, `annotate4j.classfile.utils`, `annotate4j.classfile.handler`
  — the package names as they are.

Examples: `*Areas: annotate4j.classfile.loader, annotate4j.classfile.dump*`,
`*Areas: annotate4j.classfile.validation*`.

## Notes for contributors
- Include short interface/API snippets in design docs where helpful — copied verbatim
  from the source file you read.
- When files are renamed or deleted, search the docs for every citation of the old path
  (`grep -rn "old/path/File.java" docs/ README.md`) and fix them all; remove references
  to deleted files.
- The validator's rule table lives in the root `README.md` and in
  `docs/functions/03-validator.md`; both follow the code (see `update-documents.md`).
- The seven corpus jars in `pom.xml`, `testkit/pom.xml` and `annotate4j-classfile-manipulator`
  are pinned test fixtures read as bytes only: never upgrade their versions (including via
  Dependabot — see `.github/dependabot.yml` and `docs/design/02-test-corpus.md`).

---
*Last updated: 2026-12-11*
*Areas: annotate4j-classfile*
