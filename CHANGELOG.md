# Change Log

## [Unreleased]
### Changed
- Log writers now write the message and its `Throwable` stack trace as a single entry, so they can't be interleaved with other logs. Applies to `OSLogWriter`, `XcodeSeverityWriter`, `NSLogWriter`, `SystemWriter`, `ConsoleWriter`, `CommonWriter`, `AndroidNativeLogWriter` and `RollingFileLogWriter`: [Issue](https://github.com/touchlab/Kermit/issues/490)
- `XcodeSeverityWriter` now writes stack traces to OSLog instead of `println`. OSLog may truncate very long stack traces
- `CommonWriter` now writes stack traces to stdout with the message, instead of stderr via `printStackTrace()`
- `ConsoleWriter` separates the message and stack trace with a newline instead of a space
- `MessageStringFormatter.formatMessage` skips empty `formatSeverity` and `formatTag` results, so a formatter that returns an empty string for them no longer leaves a leading space
- `ChunkedLogWriter` passes the `Throwable` only with the last chunk, so the stack trace is written once instead of once per chunk
- Added `MessageStringFormatter.formatMessage(severity, tag, message, throwable)` and `MessageStringFormatter.formatThrowable`, so formatters can customize how throwables are written: [Issue](https://github.com/touchlab/Kermit/issues/471)
- Added `NoThrowableFormatter`, which omits stack traces from the formatted message. `formatThrowable` and `NoThrowableFormatter` don't apply to `LogcatWriter`, `CrashlyticsLogWriter` or `BugsnagLogWriter`, which pass the throwable to their native APIs
- Added protected `RollingFileLogWriter.bufferLog`, so subclasses can write entries with a custom format. It prepends the timestamp when `prependTimestamp` is enabled: [Issue](https://github.com/touchlab/Kermit/issues/471)
### Deprecated
- `MessageStringFormatter.formatMessage(severity, tag, message)`. Existing overrides are still used, and the throwable is appended after them
- `OSLogWriter.callLog(severity, message, throwable)`, `OSLogWriter.logThrowable` and `OSLogWriter.formatMessage(severity, tag, message)`. Existing `callLog` and `formatMessage` overrides are still used, but `callLog(severity, message, throwable)` now always receives a `null` throwable. `OSLogWriter` no longer calls `logThrowable`; see the migration note in the iOS logging docs

## [2.2.1] - 2026-12-08
### Changed
- Added Kotlin 2.0+ support to the Gradle and IR compiler plugins (migrated to `CompilerPluginRegistrar` with K2 support, removed the obsolete `kermit-ir-plugin-native` module): [PR](https://github.com/touchlab/Kermit/pull/487), [Issue](https://github.com/touchlab/Kermit/issues/435)
- Improved Karma config to avoid timeout errors on Kotlin/JS tests: [PR](https://github.com/touchlab/Kermit/pull/488)
- No longer uploading the Dokka HTML to Maven Central: [PR](https://github.com/touchlab/Kermit/pull/494)
- Added Coil to the samples and fixed the sample build: [PR](https://github.com/touchlab/Kermit/pull/489), [PR](https://github.com/touchlab/Kermit/pull/492)
- Added website docs for the Coil extension: [PR](https://github.com/touchlab/Kermit/pull/491)
- Added agent context docs (`CLAUDE.md`, `AGENT-USAGE.md`): [PR](https://github.com/touchlab/Kermit/pull/478)

## [2.2.0] - 2026-09-1 ([Milestone](https://github.com/touchlab/Kermit/milestone/5))
### Changed
- Added `kermit-coil` extension for Coil3 support: [PR](https://github.com/touchlab/Kermit/pull/479)
- Added `WasmWasi` support to `kermit-core` and `kermit-test`: [PR](https://github.com/touchlab/Kermit/pull/484), [Issue](https://github.com/touchlab/Kermit/issues/481)
- Added `jvm`, `linux`, `mingwX64` and `Android Native` targets to the `kermit-ktor` module: [PR](https://github.com/touchlab/Kermit/pull/477), [Issue](https://github.com/touchlab/Kermit/issues/474)
- Updating `RollingFileLogWriter` to now Catch IO exceptions: [PR](https://github.com/touchlab/Kermit/pull/483), [Issue](https://github.com/touchlab/Kermit/issues/480)
- Fixing `LogcatWriter` failing issue with `UnsatisfiedLinkError`: [PR](https://github.com/touchlab/Kermit/pull/476), [Issue](https://github.com/touchlab/Kermit/issues/475)

## [2.1.0] - 2026-03-02
### Changed
- Fixed incorrect severity for `Logger.a` on Android
- Bumped `minSdk` to `23` and `compileSdk` to `36`
- Updated samples in both platforms to have code parity

## [2.0.6] - 2025-06-13
### Changed
- Fix: Issue with files not being closed by `RollingFileLogWriter`
- Update: cinterop definitions used by `OSLogWriter` now have a kermit prefix to avoid conflicts with other libraries
- New: Added an example of a test to `sample-production`

## [2.0.5] - 2024-11-20
### Changed
- Added `kermit-io` module, which contains the `RollingFileLogWriter`. This is a log writer that writes to a file with rolling logs.
- Updating `OSLogWriter` to take in three optional parameters to configure `OSLog`, and to enable/disable public logging
- Updating the WASM Implementation to match newest recommendations
- Updating kotlin version to `2.0.21`
- Updating `logThrowable` to call `throwable.stackTraceToString()` instead of `throwable.getStackTrace().joinToString("\n")`

## [2.0.4] - 2024-06-10
### Changed
- Added `ChunkedLogWriter`. This LogWriter can be used to wrap existing LogWriters and break their output into defined sizes. This is useful if your LogWriter outputs to something which limits message length (such as Logcat) (#396 thanks @psh)
```kotlin
Logger.setLogWriters(platformLogWriter().chunked(maxMessageLength = 4000))
```
## [2.0.3] - 2024-02-03

### Fixed
- Remove JUnit dependency from commonJvmMain source set (#390)

### Changed
- Kotlin 1.9.22
- [Gradle Plugin] Gradle 8.4
- [Gradle Plugin] Android Gradle Plugin 8.2.2
