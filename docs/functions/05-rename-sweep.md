# Rename Sweep Function

## Description

`RenameSweep` is the command line acceptance run of the renaming plan of the project. Its
mode `roundtrip` runs the chain "load a jar into a class space, write it back with the
jar writer, compare the two" over any set of jars; its mode `classes` renames every class
of every jar, writes the jar and asks the oracles of the renaming of the jar written
([Renaming](./06-renaming.md)). Both modes end with a failure for everything that is not
a sound run — a jar that cannot be read, a jar whose written entries differ from the
original ones, a class reference that no longer resolves, a source that holds fewer jars
than the run expects. The tool never stops at the first failure, it counts and classifies
them, and its exit code says whether the run was sound; the CI job of the plan runs it
over the seven artifacts of the corpus.

## Key Features

- **The mode `roundtrip`.** For every jar of the source: load it with `ClassSpace`, write
  it to a temporary file with the jar writer, compare the two. The command line names the
  mode first.
- **Sources.** A `.jar` or `.zip` file, or a directory searched recursively for
  `*.jar`. A source that does not exist, or a file that is neither a jar nor a zip, is a
  bad command line.
- **`--expect-jars <n>`.** The number of jars the run must find. A full run over the
  corpus expects exactly seven: a jar that is missing is a failure, never a run with one
  artifact less. Without the option any number of jars is accepted — except none.
- **What is compared.** What the jar writer promises and nothing more: the names of the
  entries and their order, the unpacked content of every entry, the last modified time to
  the second, the comment, and which entries are directories. Every difference names its
  entry. An entry the sweep did not change is written from its original bytes, so the
  round trip of a sound jar never differs; the comparison guards the writer.
- **Six kinds of failure.** A source with no jar or with another number of jars than
  expected; a jar that cannot be opened as a zip file; a jar a class file of which the
  model cannot read or the space refuses; a jar that cannot be written; an entry that
  differs after the round trip; a jar without class entries — nothing was round-tripped.
  Each failure is counted, grouped by kind and by the text two failures share, and shown
  with up to three examples that name the jar and the entry.
- **The summary and the exit code.** The summary on stdout ends with `RESULT: OK` or
  `RESULT: FAILURES=<n>`, where n is the number of failures; the exit code is 0, 1 or —
  for a bad command line — 2, with the reason and the usage on stderr and no summary.
- **The numbers of the corpus.** The summary counts the physical class entries of the
  jars, the base ones and the versioned ones under `META-INF/versions/` of a multi-release
  layout. Over the seven artifacts: 2602 class entries, 13 of them multi-release.
- **The mode `classes`.** For every jar of the source: every ordinary class of the jar —
  every class but a module descriptor — is renamed behind the package prefix `renamed/`
  (`p/A` becomes `renamed/p/A`): in the file that declares it, in every file that names
  it, in every physical file of every multi-release version. The packages keep their
  relation to each other, so no access and no override relation changes. The renaming is
  made with `Renamer` under the options of [Renaming](./06-renaming.md); the jar it
  wrote goes to a temporary file — the sweep keeps nothing — and the oracles of a class
  renaming are asked of that file.
- **`--adapt-strings`.** A string constant that spells the old name of a renamed class
  follows the renaming (`RenameOptions.adaptClassStrings(true)`); without the option
  every such constant stays and is counted among the warnings. The option belongs to the
  three rename modes — `classes`, `members` and `families`, see below — and is a bad
  command line in the mode `roundtrip`.
- **A class that cannot be renamed is diagnosed, not failed.** A renaming the mechanism
  refuses with an error — a pool that cannot hold the entry the new name needs, for one —
  leaves the class as it is: the summary lists it under *diagnosed rejected classes* with
  the code, the address and the message of the refusal, and the other classes are
  renamed. The counters always add up: *candidates = renamed + diagnosed rejected*. The
  class at fault is found by checking a suspect alone: an error in the file of a candidate
  may be caused by another candidate that needs an entry in that file, so a candidate is
  rejected when its own renaming, checked alone, is refused; candidates that each pass
  alone and fail together are all rejected and nothing is applied.
- **Six oracles of the mode `classes`, six kinds of failure.** Each is asked of the jar
  written and each turns the exit code:
  - *new validator violations*: the validator finds a violation it did not find before —
    per class file, warnings included, with the new names written back to the old ones —
    or no longer finds one it found;
  - *class files not written again as read*: the jar written cannot be read back, or a
    class file of it differs when it is written a second time;
  - *stale types*: a class entry, a descriptor or a signature names a class by its old
    name;
  - *references outside the jar*: a class reference inside the jar resolves to no class of
    the jar;
  - *state of the references*: the state of a reference after the renaming, in any runtime
    view of a multi-release jar, is not the state the renaming expects;
  - *virtual machine*: a class the virtual machine cannot initialize in a loader over the
    jar with the platform as its parent is one it could initialize before the renaming, or
    the other way round.

  The five kinds of a source and of a jar that the round trip has too — a source with no
  jar or with another number of jars than expected, a jar that cannot be opened, a jar the
  model cannot read, a jar that cannot be written, a jar without a class to rename — close
  the list of eleven.
- **The summary of the mode `classes`.** It counts the string constants the option
  adapted, the classes as *candidates, renamed, diagnosed rejected*, the class files
  written and read again, the runtime views of the spaces, the warnings by their code, the
  classes the virtual machine could not initialize before the renaming and after it, the
  failures by kind and the diagnosed rejected classes, and it ends with `RESULT: OK` or
  `RESULT: FAILURES=<n>`. Between the runtime views and the warnings the summary reports
  the cost of the run: the wall-clock **timings** of its six phases — `load` (the class
  spaces read), `link` (the walk of the linker over every file), `check` (the plans built
  over the requests), `apply` (the application of the plan), `write` (the jars written),
  `verify` (the oracles over the jars written) —, the **sites** (the places where an
  index or a name of the pool is stored, over every file of every space), the **copies**
  (the entries of the constant pools the application added), the **requests** (the rename
  requests applied) and the **peak heap** the run observed, in megabytes.
- **One thread, one output.** The sweep is single threaded: the jars of a source are
  swept one after another. A class file load always logs the injection warnings of core;
  the `main` of the tool silences that logger, so that a run prints its summary and
  nothing else. What a class of a jar prints when the virtual machine initializes it in
  the oracle — a logger of the jar, a warning of the virtual machine about a deprecated
  method — is the class's own output, and goes to the standard error of the run.
- **The mode `members`.** For every jar of the source: every field and every private or
  static method of every class — a constructor, a constant of an enumeration and a member
  the files of its class declare differently refused — is renamed, one name of its own per
  member, and the oracles of a renaming are asked of the jar written. A member the
  mechanism refuses is diagnosed and left as it is, and what a stream or the launcher
  finds by its name — `main`, a native method, the methods of serialization, the
  implementation method of a lambda, a field of a `Serializable` class — stays as it is
  with `W-LOOKED-UP-BY-NAME`, so that the oracles see only what the class files alone
  keep. The counters add up: *candidates = renamed + diagnosed rejected*.
- **The mode `families`.** What the mode `members` renames, and every internal override
  and selection family of the non-private instance methods with it — one name per family,
  for the relations of the specification are relations of one name. A family the mechanism
  refuses — one that overrides, or is what a virtual invocation of the space selects as,
  a method of a class outside the space, for one — is diagnosed with the code and left as
  it is, and the families that are left are renamed with the members.
- **`--adapt-strings`** (`classes`, `members` and `families`). A string constant that
  spells the old name of a renamed class follows the renaming
  (`RenameOptions.adaptClassStrings(true)`); without the option every such constant stays
  and is counted among the warnings. In the mode `roundtrip` the option is a bad command
  line.
- **`--save-failures <dir>`.** The directory the summary is written to, as
  `summary.txt`, and the written jar of every run that ended with a failure is kept in,
  named after its source jar (`0-snakeyaml-2.3.jar`). A sound run keeps the report and
  no jar. What a CI job saves and uploads of a failing run: the report tells what
  failed, and a kept jar replays it.
- **The summary of the modes `members` and `families`.** It counts the members — and the
  families — as *candidates, renamed, diagnosed rejected*, the class files written and
  read again, the runtime views of the spaces, the timings, the sites, the copies, the
  requests and the peak heap like the summary of the mode `classes`, the warnings by
  their code, the classes the virtual machine could not initialize before the renaming
  and after it, the failures by kind and the diagnosed rejected members and families, and
  it ends with `RESULT: OK` or `RESULT: FAILURES=<n>`.

## The CI job of the acceptance run

The job `rename-sweep` of `.github/workflows/build.yml` runs the acceptance over the
whole corpus on JDK 25 (see [Test Corpus](../design/02-test-corpus.md)). It collects the
seven test-scoped artifacts of the corpus into one directory and runs the three modes
over it, one after another:

```
RenameSweep classes --adapt-strings --save-failures sweep-failures/classes --expect-jars 7 corpus-jars
RenameSweep members --adapt-strings --save-failures sweep-failures/members --expect-jars 7 corpus-jars
RenameSweep families --adapt-strings --save-failures sweep-failures/families --expect-jars 7 corpus-jars
```

Each runs with `-Xss16m -Xmx4g`. The counts and the timings of the summaries are what
the limits of the job are fixed from: the timeout of the job and the heap of the sweeps
were measured on a green run and hold it with headroom. The same job runs the profile
`jdk24-differential`
(`mvn test -Djdk24-differential -Dtest=JdkClassFileDifferentialTest`), whose
renamed-output providers rename every source of the corpus the way the three modes do
and compare every file of the three outputs with the reading of `java.lang.classfile`.
The tool itself is built with release 21 and imports no `java.lang.classfile` — a step
of the job asserts that, so the JDK 24+ checks stay in the test profile alone. When the
job fails, it uploads the three summaries and, through the option `--save-failures`,
the written jar of every run that failed, so a failure can be replayed outside the CI.

## Related Documentation

### Technical Details
- [Class Space and Jar Writer](../design/03-class-space-and-jar-writer.md) - what the sweep loads and writes with, and what the writer promises
- [Renaming](../design/06-renaming.md) - the mechanism the mode `classes` drives
- [Test Corpus](../design/02-test-corpus.md) - the seven artifacts a full run expects, and the oracles of a class renaming

### Source Files
- src/main/java/annotate4j/classfile/handler/RenameSweep.java - the tool: the command line, the two modes, the failure kinds, the summary
- src/main/java/annotate4j/classfile/rename/Renamer.java - the mechanism the mode `classes` drives: the requests, `check()`, `apply()`
- src/main/java/annotate4j/classfile/rename/RenameOracles.java - the oracles the mode `classes` asks of the jar written
- src/main/java/annotate4j/classfile/handler/ProblemKinds.java - the failures grouped by kind with their examples
- src/main/java/annotate4j/classfile/handler/ImageSweep.java - the classification of an exception chain the failure kinds reuse
- src/test/java/annotate4j/classfile/handler/RenameSweepTest.java - TestNG test: a sound jar, a jar built from a changed model, the comparison, every failure, a bad command line; the mode `classes` on a sound jar, a class diagnosed and rejected, an oracle that turns the exit code through the hook of the tests
- src/test/java/annotate4j/classfile/tests/corpus/RenameSweepCorpusTest.java - TestNG test over the corpus: `RESULT: OK` of both modes on every artifact

### Related Functions
- [Class Space and Jar Writing](./04-class-space-and-jar-writing.md) - the chain the round trip runs over every jar
- [Renaming](./06-renaming.md) - the mechanism the mode `classes` runs over every jar

## Implementation Notes

```
RenameSweep roundtrip [--save-failures <dir>] [--expect-jars <n>] <source>
RenameSweep classes [--adapt-strings] [--save-failures <dir>] [--expect-jars <n>] <source>
  roundtrip            the mode: load every jar, write it back, compare the entries
  classes              the mode: rename every ordinary class of every jar behind the package prefix
                       renamed/, write the jar and ask the oracles of the renaming of it
  <source>             a .jar or .zip file, or a directory searched recursively for *.jar
  --adapt-strings      a string constant that spells the old name of a renamed class follows it
                       (the three rename modes; a bad command line in the mode roundtrip)
  --save-failures dir  the directory the summary is written to as summary.txt, and the written jar of every
                       failing run is kept in
  --expect-jars <n>    the number of jars the run must find; a full run over the corpus expects 7
  exit code: 0 when everything is fine, 1 when there are failures, 2 for a bad command line
```

The classes of the project and of annotate4j-core on the class path, the seven artifacts
in one directory:

```
RenameSweep roundtrip --expect-jars 7 <directory>
```

The summary of a run, with the numbers of the corpus and nothing to report:

```
mode: roundtrip
source: <directory>
jars: 7 found, expected 7
class entries: 2602 (base 2589, multi-release 13)
jars round-tripped without differences: 7
failures: 0 (sources: 0, unreadable jars: 0, load errors: 0, write errors: 0, entries with differences: 0, jars without class entries: 0)
--- failures by kind
none
RESULT: OK
```

A failing run lists every kind with its count and its examples, and a failure of any kind
or number turns the exit code to 1.

The mode `classes` over one jar of the corpus, a multi-release one with a module
descriptor:

```
RenameSweep classes --adapt-strings --expect-jars 1 snakeyaml-2.3.jar
```

```
mode: classes
source: snakeyaml-2.3.jar
jars: 1 found, expected 1
string constants adapted: 0
classes: 235 candidates, 235 renamed, 0 diagnosed rejected
class files written and read again: 238
runtime views of the spaces: 2
timings: load 4081 ms, link 132 ms, check 11259 ms, apply 20 ms, write 542 ms, verify 9405 ms
sites: 52125 reference sites
copies: 0 pool entries added
requests: 235 rename requests
peak heap: 779 MB
warnings: {W-LOOKED-UP-BY-NAME=24, W-MODULE-DESCRIPTOR=20}
classes the virtual machine could not initialize: 0 before the renaming, 0 after it
failures: 0 (sources: 0, unreadable jars: 0, load errors: 0, jars without class entries: 0, write errors: 0, new validator violations: 0, class files not written again as read: 0, stale types: 0, references outside the jar: 0, state of the references: 0, virtual machine: 0)
--- failures by kind
none
--- diagnosed rejected classes
none
RESULT: OK
```

The warnings are the ones [Renaming](./06-renaming.md) reports: a class that implements
`Serializable` is looked up by its name in a serialized stream, and a package directive of
the module descriptor names a package the renaming leaves. A run over a jar with a class
the renaming refuses lists it instead of `none`:

```
--- diagnosed rejected classes
full.jar: p/High is left as it is: [E-POOL-OVERFLOW] sample/Sample@base: the constant pool of sample/Sample@base (/tmp/renamesweep-classes…/full.jar!sample/Sample.class) holds 65 534 entries, and constant_pool_count is a u2: at most 65 534 entries fit in a pool, so the 1 the renaming would add do not fit
```

---
*Last updated: 2026-12-09*
*Areas: annotate4j.classfile.handler*
