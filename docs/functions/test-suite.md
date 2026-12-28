# Test Suite

The test suite of `annotate4j-classfile` is the TestNG source tree under
`src/test/java/annotate4j/classfile`. It is not a library surface: it is the executable
contract of the model, the loaders, the dump builder, the utilities and the validator. Its
classes are grouped by the area they pin — a corpus of real class files that is loaded,
written back and validated byte for byte, focused regression tests for the constant pool,
attributes, instructions and descriptors, one test class per validation rule, the spec
tables the `@Since` annotations are checked against, and end-to-end tests of the command
line handlers. Shared fixtures (`ClassFileFixtures`, `Corpus`, `JarFixtures`,
`LoaderWarnings`) and the committed class file resources live in the nested `testkit/`
project, which the suite consumes as a test-scoped dependency.

## Documents

- [Corpus Round-Trip, Validation and Resilience Tests](./test-suite/01-corpus-round-trip-and-resilience.md) - the corpus is loaded, dumped back byte for byte, validated and corrupted on purpose
- [Specification Coverage and Corpus Texts](./test-suite/02-specification-coverage-and-texts.md) - every construction of JVMS chapter 4 must occur in the corpus, and every descriptor and signature text must round-trip
- [Class File Structure and Loader Regression Tests](./test-suite/03-structure-and-loader-regressions.md) - pool, attribute, UTF-8, dump and loader-boundary regression tests
- [Instruction and Opcode Tests](./test-suite/04-instruction-and-opcode-tests.md) - opcode names, instruction lengths, switch alignment and concurrent instruction-list decoding
- [Validator Framework and Rule Tests](./test-suite/05-validator-and-rule-tests.md) - the validation framework walk, correct files, and one test per rule
- [Utility Tests](./test-suite/06-utility-tests.md) - modified UTF-8, descriptors and signatures
- [Version and Specification Table Tests](./test-suite/07-version-and-since-tables.md) - `ClassFileVersion` ordering and the `@Since` tables
- [Handler Tooling and Documentation Guard Tests](./test-suite/08-handler-and-documentation-tests.md) - `ImageSweep`, the instruction representation check, problem reports and the documentation guard
