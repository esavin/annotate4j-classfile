# Class Space and Jar Writer Design

## Overview

The class space is a layer **over** the model of
[One Model for Every Version](./01-one-model-for-every-version.md), not a change of it:
a `ClassFile` does not know that it has a path, and the space does not put references
between the models into the fields of the model. The space holds what a set of class files needs to be handled as
a set: the node of every logical class, the entries of every source with the bytes and
the metadata they were stored with, and the order of everything. The jar writer writes a
space back entry by entry from what the space holds; what a user calls is described in
[Class Space and Jar Writing](../functions/04-class-space-and-jar-writing.md).

## Architecture / Components

### The space
**File:** src/main/java/annotate4j/classfile/space/ClassSpace.java
**Purpose:** one space for the classes and the resources of several sources.
**Features:**
- The nodes by name, in the order the names first appeared in the sources; the entries of
  every source in one list, in the order of the sources.
- A source is added all or nothing: `SourceReader` reads it into a list of entries first,
  the space checks that list against itself — a class the space already holds, two
  entries that would be written under one path — and attaches it in one change only when
  everything passes.
- The version stamp grows by one with every change; the next source gets the sequence
  number `lastSequence + 1` only when it is attached.
- The space owns its models: `addClass` keeps the very object it is given, and a change
  of a model is announced with `markChanged`.

**API / Interface:**
```java
public static ClassSpace load(Path source) throws IOException, FieldReadException, ClassSpaceException
public ClassSpace add(Path source) throws IOException, FieldReadException, ClassSpaceException
public ClassSpace addClasses(Path source) throws IOException, FieldReadException, ClassSpaceException
public ClassSpace addClass(String binaryName, ClassFile file) throws ClassSpaceException
public ClassNode node(String name)
public Collection<ClassNode> classes()
public List<StoredEntry> entries()
public Optional<StoredEntry> entry(String path)
public long versionStamp()
public void markChanged(ClassFileEntry entry)
public Linker linker()
```

### The node
**File:** src/main/java/annotate4j/classfile/space/ClassNode.java
**Purpose:** one logical class or module with its physical files, keyed by the binary name
of the class — as {@code this_class} spells it, whatever the path of the file is — or, for
a module descriptor, by the real name of the module.
**Features:**
- The files by multi-release version, 0 being the base file; `files()` gives them with the
  base file first.
- `accessFlags(ClassFileEntry)` reads the flags of one physical file: the files of one
  class may differ.

### The entries
**File:** src/main/java/annotate4j/classfile/space/StoredEntry.java, src/main/java/annotate4j/classfile/space/ClassFileEntry.java
**Purpose:** what a source stored, kept as it was stored, so that it can be written back
as it was stored.
**Features:**
- `StoredEntry`: the source, the original path, the sequence number of the source and the
  ordinal in it, the original bytes, the time, the comment, the compression method; a
  directory entry has no bytes.
- `ClassFileEntry`: the model, the multi-release version, the flag of a module
  descriptor, the original binary name, the flag "changed". An entry of a model added by
  hand carries the version it was added for: `ClassSpace.addClass(binaryName, version,
  file)` gives a class a file per version the way a jar does, under the canonical path
  of that version.
- `outputPath()`: the original path of an entry that keeps the name of its class — even
  when the path is not the canonical one, even when only the content changed; the
  canonical path of a class that was renamed or added by hand. A module descriptor keeps
  its original path. `outputPathUnder(binaryName)` is the same question for a name the
  class does not have yet: what the renaming asks before it changes a model.

### The reader of a source
**File:** src/main/java/annotate4j/classfile/space/SourceReader.java
**Purpose:** read a source into its entries without touching the space: the entries of a
jar in the order of its central directory, the files of a directory by their relative
paths, a single class file. Every class file is read with the loader of the project; a
failure names the entry it comes from — a `FieldReadException` for a file the model
cannot read, a `ClassSpaceException` for a file that names neither its class nor its
module or that sits in an ambiguous multi-release path. The ordinal of an entry is its
position in the source, the entries a reader leaves out included.

### The multi-release paths
**File:** src/main/java/annotate4j/classfile/space/MultiReleasePaths.java
**Purpose:** say which multi-release version a path names. Only the strict form
{@code META-INF/versions/<N>/<rest>} names one — {@code N} is a decimal number of 9 or
above without leading zeros and {@code <rest>} is not empty — because a virtual machine
selects a versioned entry by comparing the directory name with the decimal string of its
own major version. The version of a class file is its path's version, 0 outside
{@code META-INF/versions/}; a class file under the prefix in any other form is refused.
The rule is public: `strictVersion(path)` and `classVersion(path, location)` are what the
preflight of the output paths of the renaming ([Renaming](./06-renaming.md)) asks which
multi-release version a path would read back as, before a model is changed.

### The manifest of a multi-release jar
**File:** src/main/java/annotate4j/classfile/space/MultiReleaseManifest.java
**Purpose:** one place that says whether the manifest of the entries of a space makes the
jar a multi-release jar — the main attribute {@code Multi-Release} is {@code true} — and
where that manifest is. The jar writer asks it before it reports
{@code W-MR-MANIFEST} (versioned class entries behind a manifest that does not say it),
and so does the renaming mechanism when it changes a versioned class file
([Renaming](./06-renaming.md)); a jar without a manifest, or with one that can not be
read, is not multi-release.

### The rule of the output paths
**File:** src/main/java/annotate4j/classfile/space/OutputPaths.java
**Purpose:** the one rule a path of the output must follow so that writing a space and
reading it again gives the same space: the path a class file is written under must read
back as a file of the same multi-release version. A base file outside
`META-INF/versions/`, a file of the version N under `META-INF/versions/N/` — anything else
would silently make the file a file of another version, or of none.
**Features:**
- Applied by the space when it attaches a class added by hand.
- Applied by the jar writer over every entry it is about to write.

### The names
**File:** src/main/java/annotate4j/classfile/space/ClassNames.java
**Purpose:** what a model says about the class or the module it declares, answered
without throwing on a malformed model: the name of the class behind {@code this_class},
the name of the module behind the {@code Module} attribute.

### The jar writer
**File:** src/main/java/annotate4j/classfile/space/JarWriter.java
**Purpose:** write a space back as a jar from what the space holds: an unchanged entry
from its original bytes, a changed class file and a class added by hand from their models.
**Features:**
- The entries in the order of the space, each under its `outputPath()`.
- A changed class file is dumped into a buffer of its own before its entry is started;
  the dump of a model is the dumper of the project.
- The zip entry gets the time, the comment and — when the source says it — the
  compression method of the stored entry; a `STORED` entry needs its size and its CRC-32
  before it is started, both computed from the content.
- The jar goes to a temporary file next to the destination, created as an ordinary new
  file; it is moved into place when it is closed and complete — with `ATOMIC_MOVE` when
  the file system can, with a replace otherwise — and deleted whenever anything fails.
- A signature covers the class files it was made for. The writer does not try to sign
  anything: as long as no class file changed, every entry is written from its original
  bytes and the signature still verifies; when one did, the entries of the signature would
  state something untrue about the output, so they are left out and reported.
- The physical layout and the runtime are two things: the space reads every versioned
  entry whatever the manifest says, and the writer reports an output whose versioned class
  entries a runtime would ignore — the manifest does not say {@code Multi-Release: true}
  — with `W-MR-MANIFEST`, at the path of the manifest.
- The preflight: before a destination or a temporary file exists, no two entries under
  one path, and the path of every class file reads back as a file of the same
  multi-release version (`OutputPaths`). The space checks the same rule when it attaches
  entries; a rename through the models can change a path afterwards, so the writer does
  not trust the space and checks again.
- The hook of the tests: what happens after an entry, the atomic move, and how the
  finished file is moved into place. The tests inject a lost disk after some entries, a
  failing move and a file system without an atomic move with it — a model that cannot be
  dumped needs no hook, a counter of the pool that lies is enough.

**API / Interface:**
```java
public JarWriter(ClassSpace space)
public JarWriteReport write(Path destination) throws IOException, FieldWriteException
```

## Design Decisions

- **A layer over the model.** The model is not told about paths, sources or other classes:
  core would read a `@FieldOrder` field that held another structure as part of the
  binary layout, a reference to another class does not always exist (most references
  leave the set), and one pool entry serves several roles. The space holds the graph.
- **The node is keyed by the class, not by the path.** A class file can be stored under
  any path; what defines the class is {@code this_class}. The path is kept as metadata of
  the entry and is what the entry is written under as long as the class keeps its name.
- **A module descriptor is keyed by its module.** The {@code this_class} of every module
  descriptor is {@code module-info}; keying by it would make every modular jar collide
  with every other. The real name is in the {@code Module} attribute.
- **A multi-release class is one node, whatever its files declare.** The versioned files
  of a class may declare other members than the base file; the space keeps every file as
  the class file of its own version and does not merge them. Which file a runtime would
  select is not a property of the space: the layout is analyzed as it is stored, whether
  or not the manifest says {@code Multi-Release}.
- **Only the strict path names a version.** A path under {@code META-INF/versions/} that
  is not of the strict form is refused for a class file: its entry would change meaning
  when written and read again. The rule is the one a virtual machine applies when it
  selects a versioned entry, so that what the space reads is what a runtime would run.
- **All or nothing.** A half-added source would be a space no analysis can trust; the
  source is read into a list first, the list is checked as a whole, and one change
  attaches it. A failed source leaves the stamp as it was and does not consume a
  sequence number.
- **Two checks before anything is attached.** A class, a module, or a file of one
  multi-release version that the space already holds is a duplicate; two entries that
  would be written under one path — whatever their kind — collide. The second check is
  what keeps several jars from writing two manifests or two descriptors under one name.
- **The original bytes are the reference, not the model.** A class file that was not
  changed is written from the bytes it was read from, not dumped from its model: the
  promise "equal to the source" then holds for whatever the model makes of a file, and
  the dump is spent on the changed class files only.
- **The destination is replaced only by a complete file.** The jar is written to a
  temporary sibling and moved into place at the end; a failure at any point — a model
  that cannot be dumped, a lost disk in the middle, a failing move — costs the temporary
  file, never the destination.
- **The stamp is the currency of caches.** An analysis over the space (the reference
  linker of the plan, an edit plan) remembers the stamp it was built for and refuses to
  answer for another one; every change of the space advances the stamp by exactly one.
  `ClassSpace.linker()` keeps the [reference linker](./04-reference-linker.md) of the
  current stamp and builds a new one when the stamp has moved on.

## Source Files

- src/main/java/annotate4j/classfile/space/ClassSpace.java - the space
- src/main/java/annotate4j/classfile/space/ClassNode.java - a logical class or module
- src/main/java/annotate4j/classfile/space/StoredEntry.java - an entry of a source
- src/main/java/annotate4j/classfile/space/ClassFileEntry.java - a class file with its model
- src/main/java/annotate4j/classfile/space/ClassSpaceException.java - the space refuses a source
- src/main/java/annotate4j/classfile/space/SourceReader.java - reads a source into entries
- src/main/java/annotate4j/classfile/space/JarWriter.java - writes the entries of a space to a jar
- src/main/java/annotate4j/classfile/space/JarWriteReport.java - what the writer found worth reporting
- src/main/java/annotate4j/classfile/space/ClassNames.java - the names a model declares
- src/main/java/annotate4j/classfile/space/MultiReleasePaths.java - the strict form of a versioned path
- src/test/java/annotate4j/classfile/space/ClassSpaceTest.java - TestNG test: a directory, a single class file, a model added by hand
- src/test/java/annotate4j/classfile/space/ClassSpaceJarTest.java - TestNG test: jars, multi-release layouts, module descriptors
- src/test/java/annotate4j/classfile/space/ClassSpaceRefusalTest.java - TestNG test: what the space refuses, and that it stays as it was
- src/test/java/annotate4j/classfile/tests/corpus/ClassSpaceCorpusTest.java - TestNG test over the artifacts of the corpus
- src/test/java/annotate4j/classfile/space/JarWriterTest.java - TestNG test: a space written back entry by entry
- src/test/java/annotate4j/classfile/space/JarWriterChangeTest.java - TestNG test: the promises of the writer and a changed space
- src/test/java/annotate4j/classfile/space/JarWriterSignatureTest.java - TestNG test: the signatures
- src/test/java/annotate4j/classfile/space/JarWriterFaultTest.java - TestNG test: nothing partial when the writer fails
- src/main/java/annotate4j/classfile/space/OutputPaths.java - the rule of the output paths
- src/main/java/annotate4j/classfile/space/MultiReleaseManifest.java - whether the manifest of the entries makes the jar multi-release
- src/test/java/annotate4j/classfile/space/JarWriterPreflightTest.java - TestNG test: the paths are checked before anything is written
- src/test/java/annotate4j/classfile/tests/corpus/JarWriterCorpusTest.java - TestNG test over the corpus: every artifact written back equal to itself

---
*Last updated: 2026-12-07*
*Areas: annotate4j.classfile.space*
