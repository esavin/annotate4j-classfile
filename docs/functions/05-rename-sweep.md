# Rename Sweep Function

## Description

`RenameSweep` is the command line acceptance run of the renaming plan of the project: the
chain "load a jar into a class space, write it back with the jar writer, compare the two"
over any set of jars, with a failure for everything that is not a sound run — a jar that
cannot be read, a jar whose written entries differ from the original ones, a source that
holds fewer jars than the run expects. The tool never stops at the first failure, it
counts and classifies them, and its exit code says whether the run was sound; the CI job
of the plan runs it over the seven artifacts of the corpus.

## Key Features

- **The mode `roundtrip`.** For every jar of the source: load it with `ClassSpace`, write
  it to a temporary file with the jar writer, compare the two. Later stages of the plan
  add the modes that rename; the command line names the mode first.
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
- **One thread, one output.** The sweep is single threaded. A class file load always logs
  the injection warnings of core; the `main` of the tool silences that logger, so that a
  run prints its summary and nothing else.

## Related Documentation

### Technical Details
- [Class Space and Jar Writer](../design/03-class-space-and-jar-writer.md) - what the sweep loads and writes with, and what the writer promises
- [Test Corpus](../design/02-test-corpus.md) - the seven artifacts a full run expects

### Source Files
- src/main/java/annotate4j/classfile/handler/RenameSweep.java - the tool: the command line, the mode, the failure kinds, the summary
- src/main/java/annotate4j/classfile/handler/ProblemKinds.java - the failures grouped by kind with their examples
- src/main/java/annotate4j/classfile/handler/ImageSweep.java - the classification of an exception chain the failure kinds reuse
- src/test/java/annotate4j/classfile/handler/RenameSweepTest.java - TestNG test: a sound jar, a jar built from a changed model, the comparison, every failure, a bad command line
- src/test/java/annotate4j/classfile/tests/corpus/RenameSweepCorpusTest.java - TestNG test over the corpus: `RESULT: OK` on every artifact

### Related Functions
- [Class Space and Jar Writing](./04-class-space-and-jar-writing.md) - the chain the sweep runs over every jar

## Implementation Notes

```
RenameSweep roundtrip [--expect-jars <n>] <source>
  roundtrip            the mode: load every jar, write it back, compare the entries
  <source>             a .jar or .zip file, or a directory searched recursively for *.jar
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

---
*Last updated: 2026-12-07*
*Areas: annotate4j.classfile.handler*
