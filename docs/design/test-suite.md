# Test Suite Design

Design documentation for the test suite under `src/test/java/annotate4j/classfile`: how the
suite is laid out, what it shares with the `testkit/` fixtures project, how it is made fast
enough to run over a whole corpus, and how the documentation itself is kept in step with
the code.

## Documents

- [Test Suite Architecture](./test-suite/01-test-suite-architecture.md) - package layout, the `focused` group, the corpus dependency, concurrency and the documentation guard
