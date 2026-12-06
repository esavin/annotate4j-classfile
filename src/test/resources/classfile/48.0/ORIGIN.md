# Origin of the 48.0 fixtures

Six class files of version 48.0 (Java 1.4) with `strictfp` and `assert` — no Maven Central
jar has 48.0 with `strictfp` (the corpus research of 2026-12-06 checked 371 jars), so these
files were compiled for this corpus. Nothing was edited after compilation.

Compiler: Temurin 8u514 (OpenJDK 1.8.0_514-b01, linux x64), `javac 1.8.0_514` — the last
javac that still accepts `-source 1.4 -target 1.4`. Archive
`OpenJDK8U-jdk_x64_linux_hotspot_8u514b01.tar.gz`, sha256
`27eda854481d20806d918b30cdd417c6bed4fd15882e24f3595dc8ae7fb5d095`, from
https://github.com/adoptium/temurin8-binaries/releases/tag/jdk8u514-b01
(GPLv2 with Classpath Exception).

Command line (run on 2026-12-06, from the directory that held `src/`):

    javac -encoding UTF-8 -Xlint:-options -source 1.4 -target 1.4 -g -d out src/Strict14.java src/Plain14.java

Sources (in `src/era14/`, written for this corpus at the Java 1.4 language level, same
licence as the project): `Strict14.java` — a `strictfp class` with `strictfp` methods,
`assert` statements, class literals, an anonymous, a local and a nested class, a `strictfp`
interface; `Plain14.java` — no assert, no strictfp.

Observed on the bytes: all files are 48.0; `Strict14.class` has 9 methods with
`ACC_STRICT` (14 strictfp methods in the set); `$assertionsDisabled` + `<clinit>` calling
`Class.desiredAssertionStatus`; class literals use the 1.4 idiom (synthetic `class$`
method and `class$...` fields with `Synthetic` attributes, `Class.forName`) because `ldc`
of a `CONSTANT_Class` needs 49.0. No class carries the class-level `ACC_STRICT` (0x0800):
javac 8 does not write it.

## sha256 of the class files

| file | sha256 |
|---|---|
| `era14/Plain14.class` | `3e99ce0e9badcdb198f3ea55012c9fbb058ebf7046340a41e8acd402ac80616d` |
| `era14/Strict14$1.class` | `a5947c06fb30895e6179355e3d3e2c79a9555391137077905d860656ce77f917` |
| `era14/Strict14$1Local.class` | `fa64003f27f093d11c736f9c31f54fdaf3007c240681b3528d822058bf0fd814` |
| `era14/Strict14$Half.class` | `5d9f910d5edbe01a24153085319a1b7829dc4a20c23335e7e5553f49f3712a84` |
| `era14/Strict14$Scale.class` | `f5160dfd47bb1b7fd83bf4b46e5ac6d1f5c75d67aad6d19b598b3c77d422dc7b` |
| `era14/Strict14.class` | `db16658fee9c5ed76cdb63a398d477c3c456377cf321dcf391d1cb13febbfed0` |
