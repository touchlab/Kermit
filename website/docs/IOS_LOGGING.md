---
sidebar_position: 26
---

# iOS Logging

There are three `LogWriter` implementations for iOS.

## XcodeSeverityWriter

This is the default `LogWriter`. It is designed for local development. Each severity is represented with an emoji. `Throwable` stack traces are written to OSLog in the same entry as the message, so they never interleave with other logs. Very long stack traces may be trimmed by OSLog (see [Long stack traces](#long-stack-traces)).

```shell
2023-03-05 08:48:03.864138-0500 KermitSampleIOS[58575:7607179] 🟢 Try a log
2023-03-05 08:48:04.622452-0500 KermitSampleIOS[58575:7607442] [Bugsnag] [INFO] Sent session 7D3188F7-2B37-4189-9F92-63BC7172D01B
2023-03-05 08:48:09.999884-0500 KermitSampleIOS[58575:7607179] 🟢 Common click count: 1
2023-03-05 08:48:11.333941-0500 KermitSampleIOS[58575:7607179] 🔵 Common click count: 2
2023-03-05 08:48:13.104265-0500 KermitSampleIOS[58575:7607179] 🟡 Common click count: 3
2023-03-05 08:48:13.568351-0500 KermitSampleIOS[58575:7607179] 🔴 Common click count: 4
```

## OSLogWriter

This is the parent class of `XcodeSeverityWriter`. There is no emoji added for severity. The message and its `Throwable` are sent to OSLog as a single entry. Long stack traces may be trimmed by OSLog. To change how the `Throwable` is written, pass a `MessageStringFormatter` that overrides `formatThrowable` (or use `NoThrowableFormatter` to omit it). `OSLogWriter` calls the formatter without the `Throwable` and appends `formatThrowable` itself, so a formatter that overrides `formatMessage(severity, tag, message, throwable)` to place the `Throwable` differently is not used for it here.

### Migrating from `logThrowable`

`OSLogWriter` no longer calls `logThrowable`, and the deprecated `callLog(severity, message, throwable)` now always receives a `null` throwable, because the stack trace is already part of the message. If you overrode `logThrowable` to write the stack trace yourself (for example, one OSLog entry per line), override `log` instead: format the message with `NoThrowableFormatter` and call `callLog(severity, message)` once for the message and once for each part of the stack trace.

In addition to the `MessageStringFormatter`, `OSLogWriter` takes in three optional parameters specific to OSLog calls:
* `subsystem` - An identifier string that's passed directly into the OSLog constructor. (See more [here](https://developer.apple.com/documentation/os/oslog/2320726-init)).
* `category` - A category within the subsystem that's passed directly into the OSLog constructor. (See more [here](https://developer.apple.com/documentation/os/oslog/2320726-init)).
* `publicLogging` - When true `OSLog` enforces logs to be public (See documentation [here](https://developer.apple.com/documentation/os/logging/generating_log_messages_from_your_code#3665948)). 

## Long stack traces

OSLog truncates long log entries (roughly 1 KB per entry). This is a limit of OSLog itself, similar to Logcat's limit on Android. Because `OSLogWriter` and `XcodeSeverityWriter` write the message and its stack trace as one entry, a long stack trace may be cut off.

Wrapping the writer with `.chunked()` does not help here: it splits the message, but the stack trace is appended to the last chunk as a whole and is not split itself. If you need the full stack trace:
* Pass a `MessageStringFormatter` that overrides `formatThrowable` to write a shorter trace (for example, only the first frames).
* Use `NoThrowableFormatter` and send the `Throwable` to a crash reporter, such as the [Crashlytics](crashreporting/CRASHLYTICS.md) or [Bugsnag](crashreporting/BUGSNAG.md) writers.

## NSLogWriter

Legacy implementation using `NSLog`.