# Origin of the 61.65535 fixture

One class file of version 61.65535 (the preview class file format of Java 17), compiled
from the source in `src/jdk17/` (written for this corpus, same licence as the project);
nothing was edited after compilation. From JDK 17 on, only the classes that use a preview
feature are marked with minor version 65535.

Compiler: OpenJDK 17.0.21.1 (Ubuntu package, linux x64), `javac 17.0.21.1`.

Command line (run on 2026-12-06, from the directory that held `src/`):

    javac -encoding UTF-8 -Xlint:-options --release 17 --enable-preview -g -sourcepath src -d out src/jdk17/Switch17.java

Preview feature: pattern matching for `switch` (JEP 406, first preview; guards use `&&`,
the `when` keyword came later). The class file adds no new attribute — the preview shows
only in the version bytes and in an `invokedynamic` `typeSwitch` bootstrap.

## sha256 of the class file

| file | sha256 |
|---|---|
| `jdk17/Switch17.class` | `b6cd0dfad668555db41f3be5259423b1be51faa1d6c88e9deb7388f23d9b6743` |
