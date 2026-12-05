# annotate4j-classfile
The Java class byte code description based on annotate4j-core annotations

Note: original code was created in 2009 years and describes all Java 6 specific features. I did not check the modern JVM specifications to reflect new features.

To start learn the Java class bytecode structure just set path to your .class file in the annotate4j.classfile.loader.ClassFileLoader class and put breakpoint after the l.load() statement. Walk across the loaded Object and learn the JVM specification, section 4 "The class File Format"

## Loading and dumping

`ClassFileDescriptor`, `ClassHandler` and `JarHandler` load with `EntrySizeSupportLoader` and dump with
`EntrySizeDumpBuilder` (`src/main/java/annotate4j/classfile/loader/`, `src/main/java/annotate4j/classfile/dump/`).
The pair is needed because of the constant pool: a `CONSTANT_Long_info` or `CONSTANT_Double_info` occupies two
positions of the pool, so the loaded `constantPoolList` holds one element per position — the entry followed by a
`null` placeholder. The loader stores the entry and the placeholder through the list element hook of annotate4j-core
(`GenericLoader.addListElement`), the dumper skips the placeholders through its counterpart
(`OutputStreamBuilder.writeListElement`); the standard dump builder rejects every `null` element. For a class file the
model covers, `dump(load(bytes))` reproduces the original bytes.

The project depends on annotate4j-core as a sibling repository: build and install it first (`mvn install` in
annotate4j-core), the CI workflow does the same.
