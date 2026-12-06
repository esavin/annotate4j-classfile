# Origin of the 60.65535 fixtures

Ten class files of version 60.65535 (the preview class file format of Java 16), compiled
from the sources in `src/jdk16/` (written for this corpus, same licence as the project);
nothing was edited after compilation. JDK 16 marks **every** class of a
`--enable-preview` compilation with minor version 65535, also `Plain16` that uses no
preview feature (records and instanceof patterns are final in 16).

Compiler: Temurin 16.0.2+7 (HotSpot, linux x64), `javac 16.0.2`. Archive
`OpenJDK16U-jdk_x64_linux_hotspot_16.0.2_7.tar.gz`, sha256
`323d6d7474a359a28eff7ddd0df8e65bd61554a8ed12ef42fd9365349e573c2c`, from
https://github.com/adoptium/temurin16-binaries/releases/tag/jdk-16.0.2%2B7
(GPLv2 with Classpath Exception). Cross-checked byte for byte with AdoptOpenJDK
16.0.1+9 (`javac 16.0.1`): identical class files.

Command line (run on 2026-12-06, from the directory that held `src/`):

    javac -encoding UTF-8 -Xlint:-options --release 16 --enable-preview -g -sourcepath src -d out src/jdk16/Shape16.java src/jdk16/Circle16.java src/jdk16/Polygon16.java src/jdk16/Square16.java src/jdk16/Expr16.java src/jdk16/Plain16.java

(The sealed group is compiled in one invocation: JDK 16 cannot resolve the classes of a
`permits` clause from the sourcepath.)

Preview structures on the bytes: `PermittedSubclasses` (second preview of sealed types,
including a `non-sealed` class) on `Shape16` and `Expr16`; `Record` on three record
classes.

## sha256 of the class files

| file | sha256 |
|---|---|
| `jdk16/Circle16.class` | `1c110cfc6026774af15771833476f524274cf4d9f610a32dda685c5d23d4a23c` |
| `jdk16/Expr16$Add.class` | `233ac680367b103a6746133e28cadbba6936531cb69572dca93746cbebe20b6a` |
| `jdk16/Expr16$Const.class` | `d46ab92e9d9caba1edd78cd32b39a59b746d501eecd7e360b45ba91131b386ef` |
| `jdk16/Expr16$Neg.class` | `a670d38b07a9f3c5004da21583178f4c93b46a5f4834a41a2630513dc11d25eb` |
| `jdk16/Expr16.class` | `e548574584b446164c72bc2be1ac35fbf6a529164af4c6deb617e0cdc0d98e37` |
| `jdk16/Plain16$Pair.class` | `c272885dbe91850204afa4eb3c072afb0f213c85302b87cd6a0724fce3de45e5` |
| `jdk16/Plain16.class` | `8988f6f74e6491631a14a2bf1b0bf25cbbba7ae9099d2e8d9e639f4174622d58` |
| `jdk16/Polygon16.class` | `1471e522a0a6ed208c1c14a3b387ede7d283271c9979071b098dcd6d42790da5` |
| `jdk16/Shape16.class` | `8ac4e9031b7009c177aba9f62b5bc54646dac25418846ce020c8d751fffb10d5` |
| `jdk16/Square16.class` | `6fbb7443dc1d4241562aceb34bed912a4f58e6138445c824500cd53cef1109f7` |
