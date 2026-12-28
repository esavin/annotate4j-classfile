# Problem Kinds and Failure Reports Function

## Description

Two pieces make the output of the sweep readable instead of a list of thousands of class file
names: a failure is turned into a *kind* — the text shared by the failures of different class
files — and the kinds are counted with a few examples each. `ProblemKinds` is the counter and
printer; the `kindOf`, `normalize`, `difference` and `firstDifference` helpers of `ImageSweep`
are what make the kinds and the byte differences.

## Key Features

- `ProblemKinds.add(String kind, String example)` — counts one problem of the given kind and
  keeps the example unless the kind already has `MAX_EXAMPLES` examples; `int total()` is the
  number of problems counted, examples included; `boolean isEmpty()`.
- `ProblemKinds.print(PrintStream out)` — prints every kind with its count and its examples, the
  most frequent kind first, ties broken by the kind text. Counts are right-aligned in a field of
  eight characters, each example follows on a line starting `e.g. `. After `MAX_PRINTED_KINDS`
  kinds the remaining ones are summed up in one line, `... and <n> more kind(s) with <m>
  problem(s) in total`.
- `ImageSweep.kindOf(Throwable failure)` — the kind of a failure: the simple class names of its
  chain of causes joined with ` <- `, then `: ` and the message of the root cause (the nearest
  cause with a message when the root has none) with every number on its own replaced by `N` and
  the text normalized; just the chain when there is no message at all.
- `ImageSweep.normalize(String message)` — the message on one line (runs of whitespace collapsed
  and trimmed), cut to `MAX_MESSAGE` characters and ending with `...` when it was longer.
- `ImageSweep.difference(byte[] written, byte[] bytes)` — the lengths written and read plus the
  offset of the first difference, or `one is the beginning of the other` when the shorter array
  is a prefix of the longer one.
- `ImageSweep.firstDifference(byte[] first, byte[] second)` — the offset of the first byte that
  differs, or the length of the shorter array when one is a prefix of the other.

## Related Documentation

### Technical Details
- [Round-Trip Sweep Design](../../design/classfile-handlers/01-round-trip-sweep.md) - design overview

### Source Files
- src/main/java/annotate4j/classfile/handler/ProblemKinds.java - the per-kind counter and the
  sorted printer, used by `ImageSweep` and `InstructionCheck`
- src/main/java/annotate4j/classfile/handler/ImageSweep.java - `kindOf`, `normalize`,
  `difference`, `firstDifference` and the example text for one failure

### Related Functions
- [Round-Trip Sweep](./01-image-sweep.md) - the four failure categories whose kinds are counted here
- [Instruction Representation Check](./02-instruction-representation-check.md) - the check whose five `ProblemKinds` instances its report prints

## Implementation Notes

A number is matched as a standalone token by
`(?<![\\p{L}_])\\d+(?![\\p{L}_])`: a digit inside an identifier such as `annotate4j` is part of
the name and stays, so failures that differ only by a constant pool index or a count fall into
one kind. The chain of causes stops at a depth of 16 or at a cause already in the chain. The
example text of a failure is the name, the class file version in parentheses, the chain and the
normalized root message; for a count mismatch of `InstructionCheck` the example adds the two
numbers (`model <n>, walker <n>`) to a local description of the mismatch.
