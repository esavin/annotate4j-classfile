# Testkit Design

The design of the `testkit` module covers how its two layers relate: the fixture layer
(`ClassFileFixtures`, `SharedPoolFixtures`, `JarFixtures`, `JarComparison`) that produces
class files and jars for tests from the model and from the raw bytes, and the corpus layer
(`Corpus`, `CompiledSources`, `SynthesizedFiles`, `LoaderWarnings`) that collects the
class files the corpus tests share and builds them once per JVM.

## Documents

- [Fixture and Corpus Architecture](./testkit/01-fixture-and-corpus-architecture.md) - the components of the module, the source families and the design decisions behind them
