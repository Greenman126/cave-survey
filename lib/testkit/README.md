# testkit: kill-the-app test helper

Package `cavesurvey.core.testkit`. Depends on nothing but the Kotlin standard library.

`StandIn.run(mainClass, args, killAfter)` starts a small program in a new JVM, waits until it prints its first `ACK`, lets it run a little longer, then kills it with SIGKILL, and returns every line it printed. The libraries' crash tests use it to check that nothing acknowledged as saved is ever lost. For tests only; not published.

## Example

```kotlin
val lines = StandIn.run(MyWriter::class.java, listOf(dir.path), killAfter = 50)
val acked = lines.filter { it.startsWith("ACK ") }
// now reopen the files in dir and check every acked record is there
```

## Gotchas

- The child JVM uses the test classpath (`java.class.path`), so the program must be on it.

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:testkit:publishToMavenLocal` and depend on `cavesurvey:testkit:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
