# Origin of the 58.65535 fixtures

Nine class files of version 58.65535 (the preview class file format of Java 14), compiled
from the sources in `src/jdk14/` (written for this corpus, same licence as the project);
nothing was edited after compilation. JDK 14 marks **every** class of a
`--enable-preview` compilation with minor version 65535, also `Plain14` that uses no
preview feature.

Compiler: AdoptOpenJDK 14.0.2+12 (HotSpot, linux x64), `javac 14.0.2` — the last GA build
of Java 14 (`adoptium/temurin14-binaries` does not exist). Archive
`OpenJDK14U-jdk_x64_linux_hotspot_14.0.2_12.tar.gz`, sha256
`7d5ee7e06909b8a99c0d029f512f67b092597aa5b0e78c109bd59405bbfa74fe`, from
https://github.com/AdoptOpenJDK/openjdk14-binaries/releases/tag/jdk-14.0.2%2B12
(GPLv2 with Classpath Exception).

Command line (run on 2026-12-06, from the directory that held `src/`):

    javac -encoding UTF-8 -Xlint:-options --release 14 --enable-preview -g -sourcepath src -d out src/jdk14/All14.java

(`All14.java` references the other four sources; `-sourcepath` pulls them in.)

Preview structures on the bytes: `Record` on the record classes, `BootstrapMethods` with
`REF_invokeStatic java/lang/runtime/ObjectMethods.bootstrap`, `MethodParameters` on the
canonical constructors; the instanceof pattern and the text block add no new structure.

## sha256 of the class files

| file | sha256 |
|---|---|
| `jdk14/All14$1.class` | `77d0ec8b9c63224e5bd15066a966da74d3059dc4c2715d8eac1304019d76f391` |
| `jdk14/All14$1Local.class` | `e00b9a0cfff7f16ae80e2d9ff009785375f57aff1be4873dcac920d3ec72fd0b` |
| `jdk14/All14$Inner.class` | `b38b0472dc31a13d5669299c8eab4715d0e88e586ecf92c480218e713e4583af` |
| `jdk14/All14$Range.class` | `74eb6b01a99a13663d096747dbf681fc7dccc2e4f2c331b72d657f88c497d311` |
| `jdk14/All14.class` | `35ec6c9bdacee6f0ace3a8d06c2c9ef39e6d2d709c59915f49a84eb16834f081` |
| `jdk14/Pattern14.class` | `fb3d411cf3f005243b4628133896f05af247bfac1b2cb62eb74ab3f1a107bd66` |
| `jdk14/Plain14.class` | `98bbc6f94e2a1ec2512811d85803e479c071ea497df6f89911dfe5008064f294` |
| `jdk14/Point14.class` | `4fae11ef14d90f5f6805ebe5cbfc7cb2d2ac550a24711fc3f44691984b50625f` |
| `jdk14/TextBlock14.class` | `18877bf376b9312d24f10aa38339a20b8c1380d4fc66914911bc6d917188523e` |
