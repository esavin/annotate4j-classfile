# Round-Trip Sweep Design

## Overview

The package is one command line tool and the two helpers it needs. `ImageSweep` owns the
command line, the sources, the round trip and the summary; `InstructionCheck` measures the
instruction representation of the `Code` attributes that were read; `ProblemKinds` counts
problems by kind and prints a few examples per kind, for both of the other two. `ImageSweep` is
the only public class of the package; the other two are package-private.

## Architecture / Components

### ImageSweep

**File:** src/main/java/annotate4j/classfile/handler/ImageSweep.java
**Purpose:** sweeps a source of class files, reads and writes each one through
`ClassFileDescriptor`, compares the bytes, classifies and counts the failures and prints the
summary with the exit code.
**API / Interface:**

```java
public static void main(String[] args)

public int run(String[] args, PrintStream out) throws IOException
```

The sweep is a pipeline over the sources — `sweepImage`, `sweepDirectory`, `sweepArchive`,
`Files.readAllBytes` for a single file — each of which hands one class file to `sweepFile`; the
result of every failure goes into `addFailure`, which counts the kind in the per-category
`ProblemKinds` of the `failureKinds` map and, when the zip was asked for, writes the failed
bytes into it. The version histogram (`versions`) and the counters `total`, `ok`, `saved` are
filled on the way, and `printSummary` prints them.

### InstructionCheck

**File:** src/main/java/annotate4j/classfile/handler/InstructionCheck.java
**Purpose:** examines every `Code` attribute of a class file that was read and counts a missing
operation list, a `toString()` that throws and a count that disagrees with
`InstructionWalker.walk`. The four counters and one `ProblemKinds` per kind of problem are
printed by `report`.
**API / Interface:**

```java
void examine(ClassFile classFile, String file)

int problemAttributes()

int internalErrors()

void report(PrintStream out)
```

Its only association with `ImageSweep` is `ImageSweep.kindOf(failure)` for the internal errors
and the kind text `getOperationList() == null` for the null list.

### ProblemKinds

**File:** src/main/java/annotate4j/classfile/handler/ProblemKinds.java
**Purpose:** maps a kind to a count and up to `MAX_EXAMPLES` examples, and prints the kinds
sorted by count.
**API / Interface:**

```java
void add(String kind, String example)

int total()

boolean isEmpty()

void print(PrintStream out)
```

## Design Decisions

- **The round trip goes through the public API.** A class file is read with
  `descriptor.getLoader(new ByteArrayInputStream(bytes)).load()` and written with
  `descriptor.getDumpBuilder(buffer).dump(structure)` — the calls a user of the library makes.
  The sweep therefore measures the library as it is used, not an internal path, and it uses the
  `ClassFileDescriptor` instance once, in both directions.
- **A failing class file never ends the sweep.** Every step that touches a class file catches
  its `Throwable`, `OutOfMemoryError` excepted, and turns it into a failure in one of the four
  categories: `read errors`, `write errors`, `written with differences`, `unreadable sources`.
  The last one covers what the source itself did not give: an `IOException` from reading a file,
  an archive entry or a single file.
- **A kind is the text shared by failures, not the failure.** `kindOf` keeps the class chain and
  the message of the root cause with the numbers taken out and the text cut to `MAX_MESSAGE`
  characters, so that the same failure met in different class files is counted once and only a
  few examples have to be kept. Each example carries the class file, its version and the numbers
  that were taken out of the kind.
- **The instruction check is a measurement, counted apart from the round trip.** A `Code`
  attribute with a problem is not a round-trip failure; the exit code adds the two counts. The
  check is switched on with `--ops` so that a sweep without it costs no extra walk, and it keeps
  its internal errors apart from the problems of the class files, because a failure of the check
  itself is a problem of the tool.
- **The model's list is compared with an independent walk.** `InstructionWalker.walk` reads the
  raw `code[]` alone, so the count comparison tests the model against a second reading rather
  than against itself; an array the walker itself cannot decode drops the comparison and is
  reported as its own kind.
- **The exit code and the last line are the interface to a build.** `run` returns `0` only when
  both counts are zero, `1` when there is any failure and `main` exits with `2` for a bad
  command line or an `IOException` of the sweep; the summary ends with `RESULT: OK` or
  `RESULT: FAILURES=<n>` so that a CI job needs to read no other line.

## Source Files

- src/main/java/annotate4j/classfile/handler/ImageSweep.java - the tool: command line, sources,
  round trip, failure classification, version histogram and summary
- src/main/java/annotate4j/classfile/handler/InstructionCheck.java - the `--ops` check of the
  `Code` attributes and its report
- src/main/java/annotate4j/classfile/handler/ProblemKinds.java - the per-kind counter and the
  sorted printer of the examples
- src/main/java/annotate4j/classfile/ClassFileDescriptor.java - the loader and dump builder the
  sweep reads and writes with
- src/main/java/annotate4j/classfile/utils/InstructionWalker.java - the raw walk the model's
  list is compared with

## Related Documentation

- [classfile-handlers Functions](../../functions/classfile-handlers.md) - what the module does from the user's side
- [classfile-handlers Design Index](../classfile-handlers.md) - the design index of the module
