# Logger Setup

A `Logger` is just a class with a `LoggerConfig` instance and a default tag.

You can create your own instance of `Logger`, or configure and call the global `Logger` instance.

```kotlin
// Local
val log = Logger(
    loggerConfigInit(platformLogWriter(NoTagLogFormatter)), 
    "MyTag"
)
log.i { "Hello Kotlin" }

// Global
Logger.setLogWriters(platformLogWriter(NoTagLogFormatter))
Logger.setTag("MyTag")
Logger.i { "Hello Kotlin" }
```

Which method you choose is up to you, but obviously a local log instance will need to be made available for you code to call, while global is available everywhere. [For example](https://github.com/touchlab/KaMPKit/blob/main/shared/src/iosMain/kotlin/co/touchlab/kampkit/KoinIOS.kt#L34), our pattern has been to inject loggers into components, with the tag applied at that point, rather than specify the tag in each call.

```kotlin
single { 
        BreedCallbackViewModel(
            get(), 
            getWith("BreedCallbackViewModel") // Convenience function to get a Logger with a tag set
        ) 
    }
```

## LoggerConfig

`LoggerConfig` defines the `minSeverity`, below which log statements will be ignored, and `logWriterList`, the collection of `LogWriter` instances that will be written to.

```kotlin
interface LoggerConfig {
    val minSeverity: Severity
    val logWriterList: List<LogWriter>
}
```

When creating our own `Logger` instances above, we call `loggerConfigInit`. That is a convenience function to create a `StaticConfig` instance.

```kotlin
fun loggerConfigInit(vararg logWriters: LogWriter, minSeverity: Severity = DEFAULT_MIN_SEVERITY): LoggerConfig =
    StaticConfig(logWriterList = logWriters.toList(), minSeverity = minSeverity)
```

### Where to do config?

`platformLogWriter()` is an `expect`/`actual` factory function. You can call it in common code, and it will create a `LogWriter` designed for the platform the code is running on.

For more complex configuration, you'll either need platform-specific entry points, or possibly your own `expect`/`actual` factory function(s).

## StaticConfig vs MutableLoggerConfig

For most use cases, once your logger is set up, you won't need to change the config. `StaticConfig` has values that can't be changed once initializd. That is what you want when creating a local `Logger` instance.

The global `Logger` uses `MutableLoggerConfig`, because values need to be changed after that instance has been initialized. It is also possible that you have a use case where the config of your local `Logger` instance needs to be changed after the instance is created. In that case, you can use `MutableLoggerConfig` instead of `StaticConfig`.

:::info Why have StaticConfig at all?

`Logger` instances are thread-safe, so `MutableLoggerConfig` needs to be thread-safe. That means config fields are volatile on the JVM and Atomic on native platforms. While the performance impact is likely negligable, if you want to maximize performance, static is better.

:::

If you really like global access, but want static config, you can just create your own global logger.

```kotlin
object MyLogger : Logger(
    config = loggerConfigInit(
        platformLogWriter(NoTagLogFormatter),
        minSeverity = Severity.Info
    ),
    tag = "MyAppTag"
)

fun hello(){
    MyLogger.i { "Hello" }
}
```

## The Kermit Gradle Plugin (Log Stripping)

For some situations, disabling logging is desirable. For example, when building release versions of apps. You can
disable logging by defining minSeverity on the logging config, but you can also run a compiler plugin and strip out
logging calls entirely. This avoids the severity check at runtime, and (slightly) reduces binary output size.

The plugin is published to Maven Central, so make sure `mavenCentral()` is in your plugin repositories
(`settings.gradle.kts`):

```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
```

Then apply the plugin in the module that contains your Kermit log calls. Use the same version as your Kermit dependency:

```kotlin
plugins {
    id("co.touchlab.kermit") version "{{LATEST_GITHUB_VERSION}}"
    //etc
}
```

If you have multiple modules, you can declare the version once in your root `build.gradle.kts` with
`id("co.touchlab.kermit") version "{{LATEST_GITHUB_VERSION}}" apply false`, then apply `id("co.touchlab.kermit")`
without a version in each module.

By default, running the plugin does nothing. You should configure the plugin with a severity:

```kotlin
import co.touchlab.kermit.gradle.StripSeverity

kermit {
    stripBelow = StripSeverity.Warn
}
```

Any log call below the configured severity will be removed. So, if you pass `Warn`, warn, error, and assert calls remain
but info and below are removed. There are some special values: `None` and `All`. `None` is default (removes nothing) and `All` removes
all logging calls.

Since `None` is the default, you only need to set it to override a level configured somewhere else. For example, if a
shared convention plugin strips below `Info` in every module:

```kotlin
// build-logic convention plugin, applied to all modules
kermit {
    stripBelow = StripSeverity.Info
}
```

a module that should keep all of its logging, such as an internal debug menu, can opt back out in its own
`build.gradle.kts`:

```kotlin
kermit {
    stripBelow = StripSeverity.None
}
```

The plugin strips the leveled calls (`v`, `d`, `i`, `w`, `e`, `a`) on `Logger`, including the global `Logger` and your own
`Logger` subclasses. Calls through other APIs, such as `log(severity, ...)` or `kermit-simple`, are not stripped.

In our production applications, we generally send error and warning level throwables to remote crash reporters, info level
is tracked in "breadcrumbs" for remote crash reporters. Debug and verbose are local-only. Sticking to that pattern, you could
configure your build as follows:

```kotlin
val releaseBuild: String by project

kermit {
    if (releaseBuild.toBoolean()) {
        stripBelow = StripSeverity.Info
    }
}
```

Add `releaseBuild=false` to `gradle.properties`, then pass in an override when building a release version
(`./gradlew build -PreleaseBuild=true`).

See the [sample-production](https://github.com/touchlab/Kermit/tree/main/samples/sample-production) sample for a working setup.
