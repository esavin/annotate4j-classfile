# annotate4j-classfile — Project Documentation

> annotate4j-classfile — Java/Kotlin project. Auto-generated navigation hub for the
> incremental documentation map maintained by the vibedocing pipeline.

- **Source root:** `/home/eugene/work/classfile/annotate4j-classfile`
- **Default branch:** `master`

How to keep this map current: [maintaining.md](./maintaining.md)

## Repository / Module Map

<!-- vibedocing:module-map (generated from the snapshot plan) -->
- **classfile-operations** — src/main/java/annotate4j/classfile/structure/operation
- **classfile-attributes** — src/main/java/annotate4j/classfile/structure/attribute
- **classfile-constant-pool** — src/main/java/annotate4j/classfile/structure/constantpool
- **classfile-annotations** — src/main/java/annotate4j/classfile/structure/annotation
- **classfile-types** — src/main/java/annotate4j/classfile/structure/types
- **classfile-stackmap** — src/main/java/annotate4j/classfile/structure/stackmapframe
- **classfile-validation** — src/main/java/annotate4j/classfile/validation
- **classfile-utils** — src/main/java/annotate4j/classfile/utils
- **classfile-handlers** — src/main/java/annotate4j/classfile/handler
- **test-suite** — src/test/java/annotate4j/classfile
- **testkit** — testkit/src/main/java
- **src** — src/main/java/annotate4j/classfile/structure, testkit/src/main/resources/classfile/59.65535/jdk15, testkit/src/main/resources/classfile/60.65535/jdk16, testkit/src/main/resources/classfile/58.65535/jdk14, testkit/src/main/resources/classfile/59.65535/src/jdk15, testkit/src/main/resources/classfile/48.0/era14, testkit/src/main/resources/classfile/60.65535/src/jdk16, testkit/src/main/resources/classfile/58.65535/src/jdk14, src/main/java/annotate4j/classfile/loader, src/main/java/annotate4j/classfile/version, testkit/src/main/resources/classfile/48.0/src/era14, testkit/src/main/resources/classfile/65.65535, testkit/src/main/resources/classfile/65.65535/src/jdk21, testkit/src/test/java/annotate4j/classfile, LICENSE, NOTICE, README.md, pom.xml, src/main/java/annotate4j/classfile, src/main/java/annotate4j/classfile/dump, src/test/java-jdk24/annotate4j/classfile/tests/corpus, testkit, testkit/src/main/resources/classfile/48.0, testkit/src/main/resources/classfile/58.65535, testkit/src/main/resources/classfile/59.65535, testkit/src/main/resources/classfile/60.65535, testkit/src/main/resources/classfile/61.65535, testkit/src/main/resources/classfile/61.65535/jdk17, testkit/src/main/resources/classfile/61.65535/src/jdk17, testkit/src/main/resources/classfile/65.65535/jdk21

## Function Documentation

<!-- Module indexes (functions/<module>.md) and flat docs (functions/<number>-<name>.md)
     are linked here as functions are documented. -->
- [Class File Operations](functions/classfile-operations.md)
- [Class File Attributes](functions/classfile-attributes.md)
- [Class File Constant Pool](functions/classfile-constant-pool.md)
- [Annotations](functions/classfile-annotations.md)
- [Class File Types](functions/classfile-types.md)
- [Stack Map Frames](functions/classfile-stackmap.md)
- [Class File Validation](functions/classfile-validation.md)
- [Class File Utilities](functions/classfile-utils.md)
- [Class File Handlers](functions/classfile-handlers.md)
- [Test Suite](functions/test-suite.md)
- [Testkit](functions/testkit.md)
- [Class File Entry Points, Root Model and Committed Fixtures](functions/src.md)


## Technical Design Documents

<!-- Module indexes (design/<module>.md) and flat docs (design/<number>-<name>.md) are
     linked here as designs are documented. -->
- [Class File Operations Design](design/classfile-operations.md)
- [Class File Attributes Design](design/classfile-attributes.md)
- [Class File Constant Pool Design](design/classfile-constant-pool.md)
- [Annotations Design](design/classfile-annotations.md)
- [Class File Types Design](design/classfile-types.md)
- [Stack Map Frames Design](design/classfile-stackmap.md)
- [Class File Validation Design](design/classfile-validation.md)
- [Class File Utilities Design](design/classfile-utils.md)
- [Class File Handlers Design](design/classfile-handlers.md)
- [Test Suite Design](design/test-suite.md)
- [Testkit Design](design/testkit.md)
- [Entry Points and Version Model Design](design/src.md)


---

## Sync Status

> The single source of truth for incremental re-runs. The pipeline advances `baseline` to
> the last fully-processed project commit and **fills the fields below automatically**
> after every run — do not edit them by hand. After you sync new upstream changes into
> `/home/eugene/work/classfile/annotate4j-classfile`, re-running the pipeline documents only `baseline..HEAD`.

- **Project source:** `/home/eugene/work/classfile/annotate4j-classfile`
- **Branch:** `master`
- **Baseline commit:** `c9ba273f4951` — ci: upgrade checkout and setup-java to v6 (Node.js 24) (classfile-split-plan.md, step 4) - actions/checkout@v4 and actions/setup-java@v4 target the deprecated Node.js 20 runtime and setup-java@v4 is deprecated; v6 runs natively on Node.js 24 with unchanged inputs (repository, path, distribution, java-version, cache)
- **Last synced:** 2026-12-28 (through `c9ba273f4951`)
