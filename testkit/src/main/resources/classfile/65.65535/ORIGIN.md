# Origin of the 65.65535 fixtures

Two class files of version 65.65535 (the preview class file format of Java 21), compiled
from the sources in `src/jdk21/` (written for this corpus, same licence as the project);
nothing was edited after compilation. From JDK 17 on, only the classes that use a preview
feature are marked with minor version 65535.

Compiler: OpenJDK 21.0.13.1 (Ubuntu package, linux x64), `javac 21.0.13.1`.

Command line (run on 2026-12-06, from the directory that held `src/`):

    javac -encoding UTF-8 -Xlint:-options --release 21 --enable-preview -g -sourcepath src -d out src/jdk21/Templates21.java src/jdk21/Unnamed21.java

Preview features: string templates (JEP 430) — `STR` compiles to
`StringConcatFactory.makeConcatWithConstants`, `FMT` to the preview-only bootstrap
`java/lang/runtime/TemplateRuntime.processStringTemplate`; an unnamed class with an
instance `main` (JEP 445) — `Unnamed21.class` has no package and carries the flags
`ACC_FINAL, ACC_SUPER, ACC_SYNTHETIC`.

## sha256 of the class files

| file | sha256 |
|---|---|
| `jdk21/Templates21.class` | `b6d94c47fcab3d77b929a1d2728ee7e1f06c253a895f27919b21b01cdc9f224c` |
| `Unnamed21.class` | `a73de8d65f98e35786940839a3bce9dc282e2ac5d5b04973fc4c1e5e8d780a9b` |
