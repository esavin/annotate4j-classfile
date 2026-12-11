# annotate4j-classfile
The Java class file format described with the annotations of annotate4j-core: one object
model for every class file version, a byte-exact dumper, an instruction layer and a
validator of the rules of the JVM specification.

To start learning the class file structure set the path to your .class file in the
annotate4j.classfile.loader.ClassFileLoader class and put a breakpoint after the
l.load() statement. Walk across the loaded Object and read the JVM specification,
section 4 "The class File Format".

## Supported class file versions

The model covers the class file versions 48.0 (Java 1.4) through 69.0 (Java 25) plus the
preview class files of these releases (minor version 65535); files below 48.0 are read
without guarantee. The coverage is verified by the tests:

- **The corpus** (packaged with the shared fixtures in the `annotate4j-classfile-testkit`
  jar, built from `testkit/`) holds 2600+ class files of every version from 48.0 to 69.0
  and of 69.65535, from four kinds of sources:
  seven Maven Central artifacts used as test-scoped dependencies (lucene-core 2.9.4,
  guava r07, jsr305 3.0.2, commons-lang3 3.4, kotlin-stdlib 1.0.7, jackson-core 2.18.3,
  snakeyaml 2.3), the committed fixtures of `testkit/src/main/resources/classfile` (48.0
  files with strictfp and assert compiled by javac 1.8.0, and the preview files of the JDK
  14/15/16/17/21 compilers, each with its sources and an ORIGIN.md), sources compiled at
  test time with the system compiler (`--release 8` … `--release 25`, and the javac of a
  JDK 17 with `--release 7` for 51.0), and files synthesized byte by byte for structures
  no compiler writes (`CONSTANT_Dynamic_info`, `ModulePackages`, `ModuleMainClass`).
- **RoundTripTest** loads every corpus file and dumps it back byte-exactly;
  **CorpusVersionsTest** asserts that every version from 48.0 to 69.0 and 69.65535 is
  present; **SpecCoverageTest** asserts that every construction of the tables of chapter
  4 of the JVM specification occurs in the corpus; **CorpusValidationTest** runs the
  validator over the corpus and expects no errors; **CorruptionResilienceTest** mutates
  the corpus files and asserts that a malformed file never escapes as an unmanaged
  exception.
- **ImageSweep** runs the round trip over a whole JDK image — 27 000+ class files of the
  running JDK — as a separate CI job (see below).

## Design

One model-superset serves all versions: every structure of every version is one set of
classes, so a version never forks the model. The knowledge "since which version a
structure exists" is metadata — the `@Since` annotation on the classes, checked against
the tables of the specification by a test. The rules of the specification are a separate
pass: the loader stays lenient and reads what it can, the validator
(`annotate4j.classfile.validation`) reports what the specification forbids.

## Loading and dumping

`ClassFileDescriptor`, `ClassHandler` and `JarHandler` load with `EntrySizeSupportLoader` and dump with
`EntrySizeDumpBuilder` (`src/main/java/annotate4j/classfile/loader/`, `src/main/java/annotate4j/classfile/dump/`).
The pair is needed because of the constant pool: a `CONSTANT_Long_info` or `CONSTANT_Double_info` occupies two
positions of the pool, so the loaded `constantPoolList` holds one element per position — the entry followed by a
`null` placeholder. The loader stores the entry and the placeholder through the list element hook of annotate4j-core
(`GenericLoader.addListElement`), the dumper skips the placeholders through its counterpart
(`OutputStreamBuilder.writeListElement`); the standard dump builder rejects every `null` element. For a class file the
model covers, `dump(load(bytes))` reproduces the original bytes.

## The class space and renaming

The renaming mechanism loads a set of class files — a jar (multi-release included), a
directory or a single `.class` file — into one **class space**, where every class sees
every other, renames a class, a package, a method, a field, an element of an annotation
or a component of a record with one request, consistently in every file of the set that
names it, and writes the jar back. No instruction byte is rewritten and no index moves:
the renaming edits the constant pool and the index fields of the loaded structures in
place or through entries added at the end of a pool, and a file the renaming did not
touch is written from its original bytes. The mechanism refuses a renaming it cannot
make consistent and says why: the report lists every problem with a code, a severity, a
message and an address in the format of the validator. An error blocks the application
of the whole set of requests, a warning does not; `apply()` is all or nothing.

```java
import annotate4j.classfile.rename.RenameOptions;
import annotate4j.classfile.rename.RenameReport;
import annotate4j.classfile.rename.Renamer;
import annotate4j.classfile.space.ClassSpace;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

public class RenameSpaceExample {

    public static String greet() {
        return "hello";
    }

    public static void main(String[] args) throws Exception {
        // a directory with one class file: the class file of this example
        Path work = Files.createTempDirectory("rename-space-example");
        Path classes = Files.createDirectories(work.resolve("classes"));
        try (InputStream in = RenameSpaceExample.class.getResourceAsStream("RenameSpaceExample.class")) {
            Files.write(classes.resolve("RenameSpaceExample.class"), in.readAllBytes());
        }

        ClassSpace space = ClassSpace.load(classes);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("RenameSpaceExample", "moved/Renamed");          // a class, into another package
        renamer.renameMethod("RenameSpaceExample", "greet", "()Ljava/lang/String;", "hello2");
        RenameReport report = renamer.check();                               // changes nothing
        if (report.hasErrors()) {
            throw new AssertionError("the renaming is refused: " + report.problems());
        }
        report = renamer.apply();                                            // all of it or nothing
        Path jar = work.resolve("out.jar");
        space.write(jar);

        // the renamed class with the renamed method is loaded from the jar, and from nowhere else
        URL[] urls = {jar.toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            Class<?> renamed = Class.forName("moved.Renamed", true, loader);
            String greeted = (String) renamed.getMethod("hello2").invoke(null);
            System.out.println(renamed.getName() + ".hello2() says " + greeted + "; "
                    + report.renames().size() + " renamings applied");
        }
    }
}
```

A non-private instance method is renamed with its **family**: every method that
overrides it or that it overrides (§5.4.5), every method a virtual invocation of the
space selects for it (§5.4.6), and the members of its candidate sets — the relations of
the specification are relations of one name, so the family is renamed with one name. A
`private` or `static` member is one declaration; a member of a multi-release class whose
files declare it identically is one logical member renamed in every file, and a request
may address one physical file of it (the `ClassFileEntry` overloads of `renameMethod`
and `renameField`) when the versions diverge. The requests of a set are resolved against
one snapshot of the space and do not cascade: a name that is taken stays taken, chains
and cycles are refused, and the plan of the set is built and checked before the first
byte changes. Before it changes anything, the plan is **rehearsed** on copies: the final
state is linked and compared with the state the renaming expects, in **every runtime
view** of a multi-release jar — an untouched reference resolves to the same declaration,
a renamed one to the expected renamed declaration, a virtual invocation selects the same
method for every runtime class — and any other outcome refuses the request
(`E-RESOLUTION-CHANGED`, `E-AMBIGUOUS-RESOLUTION`, `E-SELECTION-CHANGED`).

The jar write promises what the writer writes and nothing more: an entry the renaming
did not touch keeps its path, its order, its unpacked content, its time and its comment
(it is written from the original bytes); a class file the renaming changed keeps its
path unless the class itself was renamed, and a class file is dumped into its own buffer
first, so a failed dump leaves no partial entry. Signature files (`META-INF/*.SF`,
`*.RSA`, `*.DSA`, `*.EC`) are not carried into a jar whose class files changed, with
`W-SIGNATURES-REMOVED`: a signed jar with different content is not a sound signed jar.
A run over a jar is checked by `RenameSweep`, the acceptance tool of the plan:

```
java -Xss16m -Xmx4g -cp target/classes:<core.jar> annotate4j.classfile.handler.RenameSweep classes --adapt-strings --expect-jars 7 <directory-of-jars>
java -Xss16m -Xmx4g -cp target/classes:<core.jar> annotate4j.classfile.handler.RenameSweep members --adapt-strings --expect-jars 7 <directory-of-jars>
java -Xss16m -Xmx4g -cp target/classes:<core.jar> annotate4j.classfile.handler.RenameSweep families --adapt-strings --expect-jars 7 <directory-of-jars>
```

Every mode renames what it can of every jar, writes the jar, asks the oracles of the
renaming of it (the validator against its baseline, the bytes, the stale types, the
references inside the jar, the expected state of the references, the classes the virtual
machine cannot initialize) and ends with `RESULT: OK` or `RESULT: FAILURES=<n>`; the
exit code is 0, 1 or 2 for a bad command line. What a renaming refuses is diagnosed with
its code and left as it is, so the counters add up: `candidates = renamed + diagnosed
rejected`. The CI job `rename-sweep` runs the three modes over the seven artifacts of
the corpus on JDK 25.

**What a renaming does not keep, and says so.** Nothing outside the class files is
rewritten. A string constant that spells an old class name is data the format does not
interpret: it stays, with `W-STRING-OLD-NAME`, unless `adaptClassStrings(true)` adapts
the ordinary string constants — the name an enumeration gives its constant, the list of
component names a record's bootstrap reads, and the string values of annotations are
never adapted. The bytes of an attribute the specification does not define are opaque
and are never rewritten (`W-OPAQUE-ATTRIBUTE`); a custom attribute of a changed file may
keep anything inside it, and no guarantee is made about its contents. A native method is
bound by the binary name of its class, a serialized stream and a `META-INF/services`
file name their classes and fields, the manifest names its main class, `@kotlin.Metadata`
and `.kotlin_module` name the classes of a Kotlin module, the headers of OSGi and any
other resource may name a class by a literal — all of it is reported with the codes of
[Renaming](docs/functions/06-renaming.md) and none of it is rewritten. A lookup by name
at run time — `Class.forName`, reflection, the launcher — finds what it looks for only
under the new name. The package directives of a module descriptor (`exports`, `opens`,
`ModulePackages`) are not rewritten (`W-MODULE-DESCRIPTOR`; the class references of a
descriptor — `uses`, `provides`, `ModuleMainClass` — are), and running from a module
path is outside the guarantees of the first version. A constant of an enumeration is not
renamed in this version (`E-RESERVED-NAME`): the name `Enum.name()` returns is spelled
again in the initializer of the class. The accessor of a record component that belongs
to an override or selection family is refused (`E-RECORD-COMPONENT-FAMILY`); the
coordinated renaming is not of the first version. A class outside the space that
inherits a renamed member, or that a renamed class inherits from, is not rewritten and
is not known: what the provider of external declarations cannot read is
`W-EXTERNAL-UNKNOWN`, and what a descendant of the space does after the renaming is not
guaranteed by a green class-loading test.

The details are in the documentation map: the requests, the families, the report codes
and the limits in [Renaming](docs/functions/06-renaming.md); the space and the jar
writer in [Class Space and Jar Writing](docs/functions/04-class-space-and-jar-writing.md);
the acceptance tool in [Rename Sweep](docs/functions/05-rename-sweep.md); the design of
the texts, the plan and the application in [docs/design/](docs/design/).

## Running ImageSweep

`annotate4j.classfile.handler.ImageSweep` reads every class file of a source, writes it
back, compares the bytes and ends its summary with `RESULT: OK` or `RESULT: FAILURES=<n>`;
the exit code is 0 (everything round-trips), 1 (failures) or 2 (a bad command line). A
failing file never stops the sweep — the failure is classified (read error, write error,
written with differences, unreadable source) and reported with its exception.

```
java -Xss16m -cp target/classes:<core.jar> annotate4j.classfile.handler.ImageSweep [--ops] [--save-failures <zip>] <source>
  <source>            jrt:/          the whole image of the running JDK
                      jrt:/<module>  one module of it
                      a directory    searched recursively for *.class
                      a .class file, a .jar or a .zip file
  --ops               also check the instruction representation of every Code attribute
  --save-failures F   write the class files that failed the round trip into the zip file F
```

The sweep is single threaded and takes about 15 minutes over `jrt:/`; it needs `-Xss16m`.
The CI job `jdk-image` runs it over the image of JDK 25.

## The validator

`annotate4j.classfile.validation.RuleBasedClassFileValidator` walks a loaded `ClassFile`
and applies the rules of `annotate4j.classfile.validation.rule`; each finding is a
`Violation(ruleId, severity, message, location)` — the severity is `ERROR` (a virtual
machine that follows the specification rejects the file) or `WARNING` (nothing rejects
the file, but it is not what the specification defines for its version), the location an
address such as `method #3 «foo» (I) / attribute «Code»`:

```java
List<Violation> violations = new RuleBasedClassFileValidator().validate(classFile);
```

The rules (the Javadoc of each class in `annotate4j.classfile.validation.rule` gives the
wording and the paragraph of the JVM specification, SE 25):

| id | level | JVM spec | what it checks |
|---|---|---|---|
| V-01 | warning | §4.1 | the major version is outside the supported 48–69 |
| V-02 | error | §4.1 | from 56.0 on, the minor version is not 0 or 65535 (preview) |
| V-03 | error | §4.4 | a constant pool tag not defined in the version of the file |
| V-04 | error | §4.7 | a predefined attribute in a version that does not define it |
| V-05 | error | §§4.4, 6.5 | the operand of `invokedynamic`, and the instruction below 51.0 |
| V-06 | error | §4.9.1 | `jsr`/`ret` and the other subroutine instructions from 51.0 on |
| V-07 | error | §4.6 | a `<clinit>` without ACC_STATIC (51.0+), with arguments (53.0+) |
| V-08 | error | §4.6 | the flags of a method of an interface |
| V-09 | warning | §4.6 | 0x0800 of a method outside the major versions 46–60 (ACC_STRICT) |
| V-10 | error | table 4.4-C, §4.9.1 | a constant not loadable by `ldc`/`ldc_w`/`ldc2_w` in the version |
| V-11 | error | §4.4.8 | the reference kind of a `CONSTANT_MethodHandle_info` |
| V-12 | error | §4.9.1 | an interface method reference of `invokespecial`/`invokestatic` below 52.0 |
| V-13 | error | §4.7.25 | from 54.0 on, not exactly one `requires java.base` entry |
| V-14 | error | §§4.4.11, 4.4.12 | `CONSTANT_Module`/`CONSTANT_Package` without ACC_MODULE |
| V-15 | error | §4.7.6 | an anonymous `InnerClasses` entry that names an outer class |
| V-16 | warning | §4.1 | an access flag not assigned in the version of the file |
| S-01 | error | table 4.7-C | an attribute in a table it is not defined for, or too often |
| S-02 | error | §4.7 | the `attribute_length` of a predefined attribute |
| S-03 | error | §4.7.3 | a `Code` attribute on a native/abstract method, or none on the others |
| S-04 | error | §§4.7.29, 4.7.31 | `NestHost` with `NestMembers`; `PermittedSubclasses` on a final class |
| S-05 | error | §§4.9.1, 6.2 | a reserved or undocumented opcode in a `code[]` array |
| S-06 | error | §§4.1, 4.4.5 | an index into the constant pool that leads nowhere |

## The specification coverage matrix

`SpecCoverageTest` writes `target/spec-coverage.md` on every test run: every construction
of the tables of chapter 4 of the JVM specification — the constant pool tags (table
4.4-B), the predefined attributes with their locations (tables 4.7-B and 4.7-C), the
stack map frame kinds and verification types (table 4.7.4), the type annotation targets
(table 4.7.20-A) and the element_value tags (section 4.7.16.1) — counted over the union
of the corpus, with the first corpus file the construction was seen in. The test fails
when a construction is missing, so the matrix in `target/` is always complete on a green
build.

## API changes of the "all class file versions" work

The version stays 1.0 (the library has no external users yet), but the work changed the
API:

- `ModuleMainClassAttribute`: `mainClasIndex` → `mainClassIndex` (field, getter, setter).
- Uniform storage types: the `u2` fields of `ClassFile`, `Field` and `Method` and of
  `HasDescriptorIndex.getDescriptorIndex()` are primitive `short` everywhere (they were
  boxed `Short` in places); "no value" of a hand-built model is now 0.
- New packages: `annotate4j.classfile.version` (the `@Since` metadata and
  `ClassFileVersion`) and `annotate4j.classfile.validation` (the validator, above).
- An attribute the specification does not define is read as `UnknownAttribute` (its
  bytes kept verbatim) instead of failing the load.
- Strings are decoded as the modified UTF-8 of §4.4.7 (`utils.ModifiedUtf8`): `U+0000`
  and supplementary characters read correctly.
- The instruction layer decodes through `loader.OperationListLoader`; every operation
  knows its offset and length (`getOpcodeOffset()`/`getOpcodeLength()`); a `code[]`
  array that cannot be decoded gives `CodeAttribute.getOperationListError()` instead of
  a silent `null`; the static `OperationList.codePosition` is gone (loads are
  independent and thread-safe).
- `utils.OpcodeMap` names 0xba `invokedynamic` (it said `xxxunusedxxx1`); the unused
  `XxxUnusedXxxOperation` is deleted; `Ldc2WOperation.getMnemonic()` returns `ldc2_w`;
  `IfnonullOperation` is now `IfnonnullOperation`.
- Loading logs no `thisClassIndex` injection WARNING any more: `ClassFile.setMethodList`
  passes the index (and the major version, for the flag printing) to the methods.
- The dependency on annotate4j-core is the branch with unsigned counters (plan task
  1.5): a `byte`/`short` `@ContainerSize`/`@SkipBytes` counter is read as the unsigned
  u1/u2 of its declared width. Two behaviour changes of core: a `short` counter of 32768
  and above loads (it failed with "Negative container size" before), and a `short`
  counter of −255…−1 is now 65281…65535, not 1…255. The core branch also logs the
  "no suitable setter" injection WARNING once per field and target class of a load
  instead of once per injected instance (plan task 5.2) — a class file load used to
  produce thousands of identical WARNING lines for the objects that legitimately have
  no `setConstantPoolList`.

## Building

The project depends on annotate4j-core as a sibling repository: build and install it first (`mvn install` in
annotate4j-core), the CI workflow does the same. The shared fixtures and the corpus (`Corpus`, `ClassFileFixtures`,
`JarFixtures`, `SharedPoolFixtures`, `LoaderWarnings` and the committed `classfile` resources) live in the nested
`testkit/` project and are packaged in the `annotate4j:annotate4j-classfile-testkit:1.0` jar. Install the model
jar without compiling its tests, then `testkit`, then run the model build:

```
mvn compile jar:jar install:install
mvn -f testkit/pom.xml install
mvn verify
```

`mvn test` runs the whole suite, the corpus tests included, with
the test classes running concurrently (surefire `parallel=classes`, as many threads as the machine has cores); a
JDK 17 next to the default one provides `--release 7` (51.0), and JDK 25 compiles `--release 22` … `25` and the
preview sources — a version the running JDKs cannot produce is reported as skipped, not failed.

On a JDK 24 or newer the optional profile `jdk24-differential` adds a differential test
(`src/test/java-jdk24`): every corpus file is read by the model and by the `java.lang.classfile`
API of the JDK, and the constant pool, the attribute names, the code lengths and the
instruction boundaries are compared — the errors a byte-exact round trip cannot see:

```
mvn test -Djdk24-differential -Dtest=JdkClassFileDifferentialTest
```

## Documentation

The project documentation map lives in [docs/](docs/README.md):

- [Class File Loading and Dumping](docs/functions/01-class-file-loading-and-dumping.md) — read a class file of versions 48.0–69.0 into the model and write it back byte for byte
- [Instruction Layer](docs/functions/02-instruction-layer.md) — the derived instruction list of a `code[]` array, with the offset and the length of every instruction
- [Validator](docs/functions/03-validator.md) — the 22 rules of the JVM specification over a loaded class file
- [Class Space and Jar Writing](docs/functions/04-class-space-and-jar-writing.md) — a set of class files as one space of nodes and entries, written back as a jar
- [Rename Sweep](docs/functions/05-rename-sweep.md) — the command line acceptance run of the renaming plan over jars: the round trip, and the renaming of every class with the oracles asked of the jar written
- [Renaming](docs/functions/06-renaming.md) — rename a class, a package, a method, a field, an element of an annotation or a component of a record consistently over every class file of a space: the requests, the families, the check, the application that is all or nothing, the warnings, and what a renaming can not keep
- Technical design documents — in [docs/design/](docs/design/): [One Model for Every Version](docs/design/01-one-model-for-every-version.md), [Test Corpus](docs/design/02-test-corpus.md), [Class Space and Jar Writer](docs/design/03-class-space-and-jar-writer.md), [Reference Linker](docs/design/04-reference-linker.md), [Pool Editor](docs/design/05-pool-editor.md) and [Renaming](docs/design/06-renaming.md)

The documentation is maintained together with the code: if your change adds or alters a
capability, update the docs in the same commit — see
[docs/update-documents.md](docs/update-documents.md).
