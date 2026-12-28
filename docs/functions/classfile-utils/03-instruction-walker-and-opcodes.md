# Instruction Walking and Opcode Names Function

## Description

`InstructionWalker` decodes the `code[]` array of a `Code` attribute into the offsets of its
instructions, going by the length table of the JVM specification, §6.5, and by nothing else: it
reads the raw bytes and uses no code of the instruction model (`structure.operation`), so that
the two can be compared — a list of the model that does not agree with a walk of the same array
is silently wrong. `OpcodeMap` is the accompanying opcode-to-mnemonic table.

The walk never throws. An array it cannot decode is reported together with the instructions
found before the problem.

## Key Features

- `public static Walk walk(byte[] code)` — walks a `code[]` array from its first byte to its
  last; `Objects.requireNonNull(code, "code")` rejects a null array.
- `Walk` is an immutable result with `isDecodable()`, `getOffsets()` (the start offset of every
  instruction: strictly increasing, the first one is 0; when the walk stopped, the instructions
  before the problem), `getCount()`, `getProblemOffset()` (`-1` when the array is decodable) and
  `getProblem()` (`null` when the array is decodable). Its `toString()` reads either
  `N instructions` or `undecodable at offset N: <reason> (N instructions before it)`.
- The problems the walk reports: an undefined opcode, an instruction that runs past the end of
  the array, a `tableswitch` whose operands are cut short or with `low > high`, a
  `lookupswitch` whose operands are cut short or with a negative `npairs`, and a `wide` at the
  last byte or followed by an opcode it does not modify.
- The three variable-length instructions are read operand by operand: `tableswitch` (`0xAA`) and
  `lookupswitch` (`0xAB`), whose operands start at a multiple of four from the start of
  `code[]` with 0 to 3 bytes of padding between them and the opcode, and `wide` (`0xC4`).
- The three reserved opcodes of §6.2 — `breakpoint` (202), `impdep1` (254) and `impdep2` (255)
  — have no operands and are one byte long; the other values between 203 and 253 are undefined.
- `OpcodeMap.get(byte b)` → `public static String get(byte b)` — the mnemonic of an opcode, or
  `null` for a value the map does not hold.

## Related Documentation
### Source Files
- src/main/java/annotate4j/classfile/utils/InstructionWalker.java - the length table `LENGTHS`
  built in a static initializer, the walk and the `Walk` result class
- src/main/java/annotate4j/classfile/utils/OpcodeMap.java - the `Map<Byte, String>` of opcode
  to mnemonic filled in a static initializer
- src/main/java/annotate4j/classfile/handler/InstructionCheck.java - calls
  `InstructionWalker.walk(code == null ? new byte[0] : code)`

### Related Functions
- [Descriptors and Signatures](./02-descriptors-and-signatures.md) - the other text-oriented
  readers of the package

## Implementation Notes

`LENGTHS` is an `int[256]` filled once in a static initializer: 1 byte for every opcode from
`nop` (`0x00`) to `jsr_w` (`0xC9`) whose `Format` in §6.5 is the mnemonic alone, then the given
lengths for the opcodes of two, three, four and five bytes (`lengths(...)` and `lengthRange(...)`
helpers). `tableswitch`, `lookupswitch` and `wide` keep the `0` they are given as a default, and
so do the undefined opcodes between `0xCB` and `0xFD` — a `LENGTHS[opcode] == 0` is what makes
the walk report an undefined opcode. `wide` is accepted only before a load, store or `ret`
(four bytes) or before `iinc` (six bytes); anything else is a problem.
