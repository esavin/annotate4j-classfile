# Origin of the 59.65535 fixtures

Ten class files of version 59.65535 (the preview class file format of Java 15), compiled
from the sources in `src/jdk15/` (written for this corpus, same licence as the project);
nothing was edited after compilation. JDK 15 marks **every** class of a
`--enable-preview` compilation with minor version 65535, also `Plain15` and
`TextBlock15` that use no preview feature (text blocks are final in 15).

Compiler: AdoptOpenJDK 15.0.2+7 (HotSpot, linux x64), `javac 15.0.2` — the last GA build
of Java 15. Archive `OpenJDK15U-jdk_x64_linux_hotspot_15.0.2_7.tar.gz`, sha256
`94f20ca8ea97773571492e622563883b8869438a015d02df6028180dd9acc24d`, from
https://github.com/AdoptOpenJDK/openjdk15-binaries/releases/tag/jdk-15.0.2%2B7
(GPLv2 with Classpath Exception).

Command line (run on 2026-12-06, from the directory that held `src/`):

    javac -encoding UTF-8 -Xlint:-options --release 15 --enable-preview -g -sourcepath src -d out src/jdk15/Shape15.java src/jdk15/Circle15.java src/jdk15/Square15.java src/jdk15/Rect15.java src/jdk15/Pattern15.java src/jdk15/Point15.java src/jdk15/TextBlock15.java src/jdk15/Plain15.java

(The sealed group is compiled in one invocation: JDK 15 cannot resolve the classes of a
`permits` clause from the sourcepath.)

Preview structures on the bytes: `PermittedSubclasses` (first preview of sealed types) on
`Shape15` and `Rect15`, `Record` (second preview of records) on `Point15`, `Circle15` and
`Square15`; `NestHost` / `NestMembers` on the sealed class `Rect15`.

## sha256 of the class files

| file | sha256 |
|---|---|
| `jdk15/Circle15.class` | `1817e7708085738da483c5187ef652930e5d6e51dc5cad93aac6ab48d84b0c1f` |
| `jdk15/Pattern15.class` | `a31df9e048951670c8cf6468ce9c5169849f87a236d02c843c24e1973fb1f6c7` |
| `jdk15/Plain15.class` | `f4a80e0f1507db202f4418091758a54f7a4873b0b025cb0d0024344c5dfa48df` |
| `jdk15/Point15.class` | `f5fcae2cfe71958bb081768e23b7392e109726803f0a41fa632681547c1e7de7` |
| `jdk15/Rect15$Half.class` | `7f27fde5f2d8b8bcdb568056b758cbf0a639be54da5f6b072bc5fb809380b47c` |
| `jdk15/Rect15$Unit.class` | `7d0b81b4b11c8829302bb3adeb68cf2f0a6d57d24381f0e0eda466597269bf07` |
| `jdk15/Rect15.class` | `8e027a0f4f422b421dcffed932a4cbc005747e1196eb70322c5ed2985c1248e4` |
| `jdk15/Shape15.class` | `f7d1e2ed6f328e35ae0b13b317a79529dab6451aec72ba4c13c5a61249e67645` |
| `jdk15/Square15.class` | `fbd7852d2685a69f6b8c635d25515ea8dbf18ef0fb0b4b4fcd04a3eaf32cf086` |
| `jdk15/TextBlock15.class` | `6333f76c9e74e7cc0a40f1bbba8201e51db1bf580b72ef6221797709f5a59125` |
