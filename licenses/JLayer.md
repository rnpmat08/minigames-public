# JLayer 1.0.1

Minigames uses JLayer, an MP3 decoder distributed by JavaZOOM. The packaged mod includes it as `META-INF/jars/jlayer-1.0.1.jar`. The library's source headers state that it is available under the GNU Library General Public License version 2 or later. See [the version 2 text](JLayer-LGPL-2.0.txt). Original attribution and source notices are retained in the corresponding source archive. Minigames' own license is in `LICENSE_minigames`.

The corresponding source for the bundled decoder is `jlayer-1.0.1-sources.jar`, supplied alongside Minigames in the release archive. It is the [JavaZOOM 1.0.1 source artifact](https://central.sonatype.com/artifact/javazoom/jlayer/1.0.1). Its SHA-256 is `ecde410fc8940ab5d8d5a1d5c585870a3a194f4001701e66a27b8dd8cb7b75ce`. Fabric packaging adds mod metadata to the nested binary.

## Rebuild and replace the decoder

Use JDK 25. Work on a copy of the mod JAR and keep the original as a backup. From a new working directory beside the files:

1. Extract `jlayer-1.0.1-sources.jar` into a source directory and compile the Java files under `javazoom` with `javac --release 8 -d classes`. Apply any interface-compatible changes to the source before compiling.
2. Copy every non-Java file under the source archive's `javazoom` tree into `classes`, preserving paths. These include the decoder's four `.ser` resources.
3. Extract `META-INF/jars/jlayer-1.0.1.jar` from the copy of the Minigames JAR. Extract the nested JAR's `fabric.mod.json` and copy it to the root of `classes`.
4. From the working directory, run `jar --create --file META-INF/jars/jlayer-1.0.1.jar -C classes .`. Then update the mod JAR copy with `jar --update --file minigames-1.0.0.jar META-INF/jars/jlayer-1.0.1.jar`.
5. With Minecraft closed, install the updated copy in a disposable Fabric instance. Start Minecraft, open the Music Manager, import an MP3 and preview it. Open a game table and check play, pause and seek.

The replacement must preserve the JLayer API used by Minigames and its Fabric mod metadata. Keep the modified copy separate from the original.
