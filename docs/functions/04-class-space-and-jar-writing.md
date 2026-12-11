# Class Space and Jar Writing Function

## Description

Loads a set of class files into one **class space**: every class file of every source —
jars (multi-release or not), directories, single class files — with the classes and the
resources of the sources, so that the classes see each other by name. And writes a space
back to a jar entry by entry: a space that was only read writes its source back equal to
itself, and a space whose classes were changed writes the changed class files from their
models and everything else as it was stored.

## Key Features

- **One space, several sources.** `ClassSpace.load(Path)` reads a source into a new space;
  `add(Path)` adds a source to a space with its classes, its resources and its directory
  entries; `addClasses(Path)` adds only the class files of a source, so that several jars
  can share a space without colliding on their manifests.
- **Sources.** A {@code .jar} or {@code .zip} file — its entries in the order of its
  central directory, directory entries and resources included; a directory, searched
  recursively for class files, every other file a resource under its relative path; a
  single {@code .class} file. Every class file is read with the loader of the project
  ([Class File Loading and Dumping](./01-class-file-loading-and-dumping.md)).
- **Multi-release jars.** A class of a multi-release jar is one node with one file per
  version: the base file and every file under {@code META-INF/versions/N/}
  (`ClassFileEntry.version()` is 0 for the base file and {@code N} for a versioned one).
  The files are analyzed as they are stored, whatever the manifest says; the versioned
  files may declare more or other members than the base file — every file is the class
  file of its own release. A class file under {@code META-INF/versions/} whose path is
  not of the strict form {@code META-INF/versions/<N>/<rest>} — {@code N} a decimal
  number of 9 or above without leading zeros, {@code <rest>} not empty — is refused with
  a {@code ClassSpaceException} naming the entry: a virtual machine would never select
  it, and writing and reading it again could change the version it belongs to. A
  resource under such a path is a resource like any other.
- **Module descriptors.** A class file with the {@code ACC_MODULE} flag is a node named by
  the real name of its module — the {@code module_name_index} of its {@code Module}
  attribute — never by {@code module-info}, the {@code this_class} of every descriptor:
  two modular jars in one space do not look like one class named twice. The node is a
  module (`ClassNode.isModule()`, `ClassFileEntry.isModule()`); a descriptor that exists
  only as a versioned file has no base file.
- **A node per logical class.** `ClassSpace.node(String name)` gives the
  `ClassNode` of a class — keyed by the binary name its {@code this_class} spells — or
  {@code null}; `classes()` gives every node. A node holds its files:
  `files()` (the base file first, then the versioned files by ascending version),
  `base()` (empty for a class that exists only as versioned files),
  `version(ClassFileEntry)` and `accessFlags(ClassFileEntry)`.
- **An entry per physical file.** `ClassSpace.entries()` gives every entry of the space in
  the order of the sources and, within a source, in the order of the source. An entry
  (`StoredEntry`) knows its source (`source()`), the path it was stored under
  (`originalPath()`), its position in the source (`sourceSequence()`, `ordinal()`), its
  bytes as they were (`originalBytes()`), its time and its comment. A class file is a
  `ClassFileEntry` that also holds its model (`classFile()`), its multi-release version
  (`version()`) and its name (`binaryName()`). `entry(String path)` finds the entry a
  path was stored under.
- **A model added by hand.** `addClass(String binaryName, ClassFile)` makes a model the
  base file of the node of its class; the space keeps the very object it is given. The
  name must be the class the model declares — otherwise an
  `IllegalArgumentException`. `addClass(String binaryName, int version, ClassFile)` makes
  a model the file of one multi-release version of the node: the base file for the
  version 0, the file of version `N` — 9 or above — under `META-INF/versions/N/` for
  any other, one file per version; a version that is neither 0 nor 9 or above is an
  `IllegalArgumentException`, a second file of one version a `ClassSpaceException`.
- **The order of everything.** `entries()` gives the class files, the resources and the
  directory entries of all sources in the order {@code (sourceSequence, ordinal)}: the
  sources in the order they were added, the entries of one source in the order of the
  source. A model added by hand is a source of its own with one entry.
- **All or nothing.** A source is read and checked as a whole before anything is attached:
  when it fails, the space is exactly as it was — its nodes, its entries and its stamp —
  and the next source gets the sequence number the failed one did not consume.
- **What is refused.** A `FieldReadException` whose message names the entry for a class
  file the model cannot read. A `ClassSpaceException` that names the class and both files
  for a class or a module the space already holds, in the same multi-release version; one
  that names both entries when two would be written under one path — a second manifest,
  or two module descriptors that would both be `module-info.class`; one for a class file
  that names neither its class nor its module; one for a source that is neither a jar, a
  directory nor a class file, or a file with the name of a jar that is no zip file. A
  missing source is a `NoSuchFileException`.
- **The version stamp.** `versionStamp()` grows with every change of the space — a
  source added, a class added by hand, a model marked as changed with
  `markChanged(ClassFileEntry)`, a class renamed through its models and announced with
  `renameNode(String, String)`. The space owns its models: a change of a model is not
  seen by the space until it is announced. `renameNode(oldName, newName)` is what the
  renaming mechanism ([Renaming](./06-renaming.md)) calls after it changed the
  `this_class` entry of every file of a class: from then on the node is found under the
  new name and under no other, at the same place among the nodes with the same files, and
  every file of the node must already declare the new name.

## Writing a Jar

- **One call.** `ClassSpace.write(Path)` writes the space to a jar and returns a
  `JarWriteReport`; `new JarWriter(space).write(Path)` is the same without going through
  the space. The directory of the destination must exist.
- **What is written.** Every entry of `entries()` under its `outputPath()`, in the order
  of the space. An entry that was not changed is written from its original bytes; a class
  file whose model was changed (`markChanged`) and a class added by hand are written from
  their models with the dumper of the project.
- **The path of an entry.** An entry that keeps the name of its class keeps the path it
  was stored under — even when that is not the canonical path of the class, and even when
  only its content changed. The canonical path, `<binary name>.class` or
  `META-INF/versions/N/<binary name>.class`, is given to a class whose name changed and to
  a class added by hand. A module descriptor always keeps its path.
  `ClassFileEntry.outputPathUnder(String)` says which path a class file would be written
  under if its class had a given binary name — the renaming mechanism asks it before it
  renames.
- **The paths are checked before anything is written.** Two entries that would be written
  under one path — a zip with one name twice is refused already when it is read — and a
  path that would change the version of a class when written and read again: a base file
  under `META-INF/versions/N/`, or a file of one version under the directory of another.
  The space refuses a class added by hand under such a path, and the writer checks every
  path again before it creates a destination or a temporary file: a `ClassSpaceException`
  that names the path, and nothing is written.
- **What is promised.** The names of the entries and their order, the unpacked content of
  every entry, the last modified time to the second, the comment of an entry, and which
  entries are directories. Not promised: the compression method (kept when the source
  says it), the extra fields, the platform attributes, the archive comment, the exact
  compressed bytes.
- **Nothing partial.** A changed class file is serialized into a buffer of its own before
  its entry is started, so a model that cannot be written leaves no half entry. The jar
  goes to a temporary file next to the destination and is moved into place — atomically
  when the file system can, with a plain replace otherwise — only when it is complete.
  When anything fails, a model that cannot be dumped, a disk lost after some entries, an
  unchecked exception on the way, a move that fails, the temporary file is gone, a
  destination that existed still holds what it held, and a destination that did not exist
  is not created. A space can be written over its own source: the source is read
  completely while it is loaded.
- **Signatures.** A signed jar that was not changed — no class file changed, none added
  by hand — keeps every entry of its signature and still verifies. When at least one class
  file changed or was added, the entries of a signature are not carried over — the direct
  children of `META-INF/` whose name, without regard to case, starts with `SIG-` or ends
  with `.SF`, `.RSA`, `.DSA` or `.EC` — because the signature covers class files that are
  no longer what was signed; each is reported with `W-SIGNATURES-REMOVED`. The manifest,
  with its digest attributes, is not rewritten: the output is an unsigned jar. A file with
  such a name anywhere else is an ordinary file and stays.
- **The report.** `JarWriteReport.problems()` gives what the writer found worth reporting,
  each with a code that starts with {@code W-}, a message and the path of the entry it is
  about; `removedSignatures()` gives the paths of the entries of a signature the writer did
  not carry over.
- **Versioned entries without the attribute.** The multi-release layout of a source is
  analyzed as it is stored, whatever its manifest says; whether a runtime would select the
  versioned files is another question — it does so only when the manifest says
  {@code Multi-Release: true}. An output that holds versioned class entries and whose
  manifest does not say it — a jar built that way, or the classes of a multi-release jar
  added with `addClasses`, without their manifest — is reported with `W-MR-MANIFEST`; the
  manifest is not rewritten.

## Related Documentation

### Technical Details
- [Class Space and Jar Writer](../design/03-class-space-and-jar-writer.md) - nodes and entries, the all-or-nothing loading, the temporary file and the atomic move
- [Class File Loading and Dumping](./01-class-file-loading-and-dumping.md) - the loader every class file of a source is read with

### Source Files
- src/main/java/annotate4j/classfile/space/ClassSpace.java - the space: sources, nodes, entries, the version stamp
- src/main/java/annotate4j/classfile/space/ClassNode.java - one logical class or module and its files
- src/main/java/annotate4j/classfile/space/ClassFileEntry.java - a class file of a source with its model
- src/main/java/annotate4j/classfile/space/StoredEntry.java - an entry of a source as it was stored
- src/main/java/annotate4j/classfile/space/ClassSpaceException.java - a source cannot become part of a space
- src/main/java/annotate4j/classfile/space/JarWriter.java - writes the entries of a space to a jar
- src/main/java/annotate4j/classfile/space/JarWriteReport.java - what the writer found worth reporting
- src/main/java/annotate4j/classfile/space/OutputPaths.java - the rule a path of the output must follow so that write and read again give the same space
- src/test/java/annotate4j/classfile/space/ClassSpaceTest.java - TestNG test: a directory, a single class file, a model added by hand
- src/test/java/annotate4j/classfile/space/ClassSpaceVersionedModelTest.java - TestNG test: a model added by hand as the file of a multi-release version
- src/test/java/annotate4j/classfile/space/ClassSpaceJarTest.java - TestNG test: jars, multi-release layouts, module descriptors, ambiguous paths, the order of several sources
- src/test/java/annotate4j/classfile/space/ClassSpaceRefusalTest.java - TestNG test: duplicates, colliding paths, nameless class files, unreadable class files, a failed source leaves the space as it was, `markChanged`
- src/test/java/annotate4j/classfile/tests/corpus/ClassSpaceCorpusTest.java - TestNG test over the artifacts: jackson-core, snakeyaml and lucene-core with their nodes and entries
- src/test/java/annotate4j/classfile/space/JarWriterTest.java - TestNG test: a jar and a directory written back entry by entry
- src/test/java/annotate4j/classfile/space/JarWriterChangeTest.java - TestNG test: the promised level and no further, a content-only change keeps the path, the identity of the nodes after a reload, a module descriptor keeps its path, `W-MR-MANIFEST`
- src/test/java/annotate4j/classfile/space/JarWriterSignatureTest.java - TestNG test: a signed jar that was not changed still verifies; a changed one loses the signature files and is unsigned
- src/test/java/annotate4j/classfile/space/JarWriterFaultTest.java - TestNG test: a model that cannot be dumped, a lost disk, a failing move, the fallback without an atomic move, writing over the source, an unusable destination
- src/test/java/annotate4j/classfile/space/JarWriterPreflightTest.java - TestNG test: two entries under one path, a path that would change the version of a class, a zip with one name twice
- src/test/java/annotate4j/classfile/tests/corpus/JarWriterCorpusTest.java - TestNG test over the corpus: every artifact written back equal to itself
- testkit/src/main/java/annotate4j/classfile/JarFixtures.java - jars for the tests, entry by entry
- testkit/src/main/java/annotate4j/classfile/JarComparison.java - the independent comparison of two jars at the promised level

### Related Functions
- [Class File Loading and Dumping](./01-class-file-loading-and-dumping.md) - reads every class file of a source
- [Validator](./03-validator.md) - checks the model of every class file of a space

## Implementation Notes

```java
ClassSpace space = ClassSpace.load(Path.of("classes"));      // a directory, a jar or a .class file
ClassNode node = space.node("pkg/Alpha");                     // null when the space does not hold the class
ClassFileEntry base = node.base().orElseThrow();              // the file that is not multi-release
ClassFile model = base.classFile();                           // the model the space owns
StoredEntry resource = space.entry("pkg/readme.txt").orElseThrow();

ClassSpace jar = ClassSpace.load(Path.of("app.jar"));         // multi-release: one node, a file per version
for (ClassFileEntry file : jar.node("com/x/Foo").files()) {
    System.out.println(file.version() + " " + file.originalPath());
}

JarWriteReport report = space.write(Path.of("out.jar"));      // the space as a jar, entry by entry
for (JarWriteReport.Problem problem : report.problems()) {
    System.out.println(problem.code() + " " + problem.location() + ": " + problem.message());
}
```

The example below builds a space from a directory and writes it as a jar. It is compiled
and executed by `DocumentationTest`
(`src/test/java/annotate4j/classfile/tests/docs/DocumentationTest.java`), so it always
matches the current public API:

```java
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.JarWriteReport;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public class WriteJarExample {

    public static void main(String[] args) throws Exception {
        // a directory with one class file and one resource: its own class file, and a text
        Path work = Files.createTempDirectory("write-jar-example");
        Path classes = Files.createDirectories(work.resolve("classes").resolve("example"));
        try (InputStream in = WriteJarExample.class.getResourceAsStream("WriteJarExample.class")) {
            Files.write(classes.resolve("WriteJarExample.class"), in.readAllBytes());
        }
        Files.writeString(classes.resolve("readme.txt"), "not a class file");

        ClassSpace space = ClassSpace.load(work.resolve("classes"));
        Path jar = work.resolve("out.jar");
        JarWriteReport report = space.write(jar);
        if (!report.problems().isEmpty()) {
            throw new AssertionError("nothing to report: " + report.problems());
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (var entry : java.util.Collections.list(zip.entries())) {
                System.out.println(entry.getName());
            }
        }
        System.out.println(space.classes().size() + " class written to " + jar.getFileName());
    }
}
```

---
*Last updated: 2026-12-11*
*Areas: annotate4j.classfile.space*
