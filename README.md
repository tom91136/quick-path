# quick-path

[![CI](https://github.com/tom91136/quick-path/actions/workflows/ci.yml/badge.svg)](https://github.com/tom91136/quick-path/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/net.kurobako/quick-path_3)](https://central.sonatype.com/artifact/net.kurobako/quick-path_3)
[![Javadoc](https://javadoc.io/badge2/net.kurobako/quick-path_3/javadoc.svg)](https://javadoc.io/doc/net.kurobako/quick-path_3)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)

A small Scala 3 utility module providing lightweight, idiomatic extensions around
`java.nio.file.Path` and related filesystem APIs.
It is intentionally minimal but with batteries included: utilities such as hashing and actions on
directories (e.g. copy, move, delete, walk) are provided.
If you want more complete filesystem abstraction,
consider [better-files](https://github.com/pathikrit/better-files), [os-lib](https://github.com/com-lihaoyi/os-lib),
or the io module in [fs2](https://github.com/typelevel/fs2).

The primary difference to better-file and os-lib is that we use Scala 3 extension methods on
`java.nio.file.Path` instead of another type.
This preserves the fluent API as seen in better-file but has better interoperability with the JDK
world.

## Features

- **Extension methods** on `Path`, `FileSystem`, and `String`
- Path construction via infix  `/` operators
- Basic path manipulation (base name, extension, parent, etc)
- Zip / JAR filesystem creation and reading on the JVM and Scala Native
- Directory utilities, all with recursive variants:
    - listing and walking with file attributes (eager and lazy)
    - delete
    - clear (empties)
    - copy or move
- Utilities for:
    - Reading and writing bytes and strings
    - Atomic staged file writes (`writeAtomically`) and strict atomic renames (`atomicMoveTo`)
    - Safe moves (`moveTo`): an existing target is only replaced on request
    - Extension and sibling-name helpers (`ext`, `hasExt`, `withName`)
    - Appending and truncating files
    - Temporary files and directories
    - Recursive copy and move
    - Hashing (`md5`, `sha1`, `sha256`, `sha512`)

## Compatibility

`quick-path` is published for the JVM and Scala Native. The JVM artifact requires JVM 17 or newer
and is tested on JVM 17, 21, and 25. The Native artifact uses Scala Native 0.5 and runs the same
real-filesystem test suite as the JVM artifact.

Scala.js is intentionally not published: Scala.js has neither `java.nio.file.Path` nor a process
filesystem. `org.scalajs.dom.File` represents browser-selected or in-memory file contents and
metadata; it is not a filesystem path and cannot preserve this library's API.

On Native, hashing streams through the vendored BearSSL 0.6 implementations of MD5, SHA-1,
SHA-256, and SHA-512. Scala Native compiles that portable C source as part of the downstream Native
link, so hashing requires no separately installed crypto library on Linux, macOS, or Windows.
`FileStore` statistics use the host filesystem APIs. Because Scala Native has no ZIP filesystem
provider, `openZipFs` extracts to a temporary host directory and writes the archive back when the
returned `FileSystem` is closed. Paths obtained from that filesystem are only valid until it is
closed, just as with the JDK ZIP provider. `posixAttrs` is currently accepted but is not encoded
into Native ZIP entries.

## Installation

Add to your SBT project:

```scala sc:nocompile ignore
libraryDependencies += "net.kurobako" %% "quick-path" % "0.1.0"
```

For a Scala Native project using `sbt-scala-native`, use `%%%`:

```scala sc:nocompile ignore
libraryDependencies += "net.kurobako" %%% "quick-path" % "0.1.0"
```

Or Scala CLI:

```scala sc:nocompile ignore
//> using dep net.kurobako::quick-path::0.1.0
```

## Usage

```scala
import scala.util.Using

import net.kurobako.paths.*

val p = ("data" / "input.txt").createParentIfMissing()

p.writeString("hello")
println(p.readString())

val tmp = temp.dir("example")
tmp.clear()

val size = ("data" / "logs").sizeInBytes()

Using(("data" / "archive.zip").openZipFs(create = true)) { fs =>
  (fs :/ "entry.txt").writeString("hello")
}
```

## Release process

Releases are published to Maven Central by GitHub Actions. The version is derived from the Git tag,
so a tag named `v0.1.0` publishes version `0.1.0`.

1. One-time repository setup:

   - Verify the `net.kurobako` namespace in the [Central Portal](https://central.sonatype.com/).
   - Generate a Central Portal user token and configure these GitHub repository secrets:

     ```bash
     gh secret set PUBLISH_USER
     gh secret set PUBLISH_PASSWORD
     gpg --armor --export-secret-keys <KEY_ID> | gh secret set PUBLISH_SECRET_KEY
     gh secret set PUBLISH_SECRET_KEY_PASSWORD
     ```

2. Prepare the release on `main`: update dependency examples in this README and move the relevant
   entries in [CHANGELOG.md](https://github.com/tom91136/quick-path/blob/main/CHANGELOG.md) under
   the release version and date. Then verify it:

   ```bash
   scala-cli fmt . --check
   scala-cli test . --platform jvm --scala 3.3.7
   scala-cli test . --platform scala-native --scala 3.3.7
   scala-cli --power publish local project.scala src/main/scala --platform jvm --project-version 0.0.0-SNAPSHOT
   scala-cli --power publish local project.scala src/main/scala --platform scala-native --project-version 0.0.0-SNAPSHOT
   git status --short
   git push origin main
   ```

   Wait for CI to pass. On normal pushes, pull requests, and manual runs, CI publishes both artifacts
   only to its ephemeral local repository and checks that the Native JAR contains its C sources and
   BearSSL license; it does not upload them. To request an extra manual dry run:

   ```bash
   gh workflow run ci.yml --ref main
   ```

3. Create and push an annotated release tag:

   ```bash
   version=0.1.0
   git tag -a "v$version" -m "Release $version"
   git push origin "v$version"
   ```

   A pushed `v*` tag is the only event that runs the credentialed publish job. The job publishes
   both JVM and Scala Native artifacts with `scala-cli publish --ci`. Check the
   [CI workflow](https://github.com/tom91136/quick-path/actions/workflows/ci.yml), then verify the
   [JVM](https://central.sonatype.com/artifact/net.kurobako/quick-path_3) and
   [Native](https://central.sonatype.com/artifact/net.kurobako/quick-path_native0.5_3) artifacts on
   Maven Central.

## License

Licensed under the [Apache License 2.0](https://github.com/tom91136/quick-path/blob/main/LICENSE).

The vendored BearSSL 0.6 hash implementations used for Scala Native are licensed under the
[MIT License](https://github.com/tom91136/quick-path/blob/main/.native-resources/META-INF/LICENSES/BearSSL.txt).
