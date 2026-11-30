/*
 * Copyright (c) 2022 Touchlab
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the specific language governing permissions and limitations under the License.
 */

package co.touchlab.kermit

import co.touchlab.kermit.darwin.kermit_darwin_log_create
import co.touchlab.kermit.darwin.kermit_darwin_log_public_with_type
import co.touchlab.kermit.darwin.kermit_darwin_log_with_type
import kotlinx.cinterop.ExperimentalForeignApi
import platform.darwin.OS_LOG_TYPE_DEBUG
import platform.darwin.OS_LOG_TYPE_DEFAULT
import platform.darwin.OS_LOG_TYPE_ERROR
import platform.darwin.OS_LOG_TYPE_FAULT
import platform.darwin.OS_LOG_TYPE_INFO
import platform.darwin.os_log_type_t

/**
 * Write log statements to darwin OSLog.
 *
 * Takes in three optional parameters specific to OSLog calls:
 *   subsystem - An identifier string that's passed directly into the OSLog constructor. (See documentation https://developer.apple.com/documentation/os/oslog/2320726-init)
 *   category - A category within the subsystem that's passed directly into the OSLog constructor. (See documentation https://developer.apple.com/documentation/os/oslog/2320726-init)
 *   publicLogging - When true OSLog enforces logs to be public (See documentation https://developer.apple.com/documentation/os/logging/generating_log_messages_from_your_code#3665948)
 */
open class OSLogWriter internal constructor(
    private val messageStringFormatter: MessageStringFormatter,
    private val darwinLogger: DarwinLogger,
) : LogWriter() {

    constructor(
        messageStringFormatter: MessageStringFormatter = DefaultFormatter,
        subsystem: String = "",
        category: String = "",
        publicLogging: Boolean = false,
    ) : this(
        messageStringFormatter,
        DarwinLoggerActual(subsystem, category, publicLogging),
    )

    override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
        // Routed through the deprecated overload so subclasses that override it keep being called. The throwable is
        // already part of the formatted message, so it is not passed along.
        @Suppress("DEPRECATION")
        callLog(
            severity,
            formatMessage(
                severity = severity,
                message = Message(message),
                tag = Tag(tag),
                throwable = throwable,
            ),
            null,
        )
    }

    /**
     * Writes an already formatted message, including any stack trace, to OSLog as a single entry.
     */
    open fun callLog(severity: Severity, message: String) {
        val osLogSeverity = kermitSeverityToOsLogType(severity)
        darwinLogger.log(osLogSeverity, message)
    }

    /**
     * Formats a log entry: the result of the legacy `formatMessage(severity, tag, message)`, followed by
     * [MessageStringFormatter.formatThrowable] on a new line when a [throwable] is present.
     *
     * The [MessageStringFormatter] is called without the throwable, so on this writer only
     * [MessageStringFormatter.formatThrowable] customizes how the throwable is written. A formatter that overrides
     * `formatMessage(severity, tag, message, throwable)` to place the throwable differently is not used for it here.
     */
    open fun formatMessage(severity: Severity, tag: Tag, message: Message, throwable: Throwable?): String {
        // Delegates to the legacy overload so subclasses that only override it keep working.
        @Suppress("DEPRECATION")
        val formattedMessage = formatMessage(severity, tag, message)
        if (throwable == null) return formattedMessage

        val formattedThrowable = messageStringFormatter.formatThrowable(throwable)
        if (formattedThrowable.isEmpty()) return formattedMessage

        return "$formattedMessage\n$formattedThrowable"
    }

    // Added to do some testing on log format. https://github.com/touchlab/Kermit/issues/243
    @Deprecated(
        "The throwable is now included in the formatted message. Override callLog(severity, message) instead. " +
            "This overload will be removed in a future release.",
    )
    open fun callLog(severity: Severity, message: String, throwable: Throwable?) {
        callLog(severity, message)
        if (throwable != null) {
            @Suppress("DEPRECATION")
            logThrowable(kermitSeverityToOsLogType(severity), throwable)
        }
    }

    @Deprecated(
        "No longer called by OSLogWriter. The throwable is included in the formatted message; customize it with " +
            "MessageStringFormatter.formatThrowable. This function will be removed in a future release.",
    )
    open fun logThrowable(osLogSeverity: os_log_type_t, throwable: Throwable) {
        darwinLogger.log(osLogSeverity, throwable.stackTraceToString())
    }

    @Deprecated(
        "Override formatMessage(severity, tag, message, throwable) instead. Existing overrides are still used, and the " +
            "throwable is appended after them. This overload will be removed in a future release.",
    )
    open fun formatMessage(severity: Severity, tag: Tag, message: Message): String =
        messageStringFormatter.formatMessage(null, tag, message, null)

    private fun kermitSeverityToOsLogType(severity: Severity): os_log_type_t = when (severity) {
        Severity.Verbose, Severity.Debug -> OS_LOG_TYPE_DEBUG
        Severity.Info -> OS_LOG_TYPE_INFO
        Severity.Warn -> OS_LOG_TYPE_DEFAULT
        Severity.Error -> OS_LOG_TYPE_ERROR
        Severity.Assert -> OS_LOG_TYPE_FAULT
    }
}

internal interface DarwinLogger {
    fun log(osLogSeverity: os_log_type_t, message: String)
}

@OptIn(ExperimentalForeignApi::class)
private class DarwinLoggerActual(subsystem: String, category: String, publicLogging: Boolean) : DarwinLogger {
    private val logger = kermit_darwin_log_create(subsystem, category)!!

    // see https://developer.apple.com/documentation/os/logging/generating_log_messages_from_your_code?language=objc
    // iOS considers everything coming from Kermit as a dynamic string, so without publicLogging=true, all logs are
    // private
    private val darwinLogFn: (osLogSeverity: os_log_type_t, message: String) -> Unit = if (publicLogging) {
        { osLogSeverity, message -> kermit_darwin_log_public_with_type(logger, osLogSeverity, message) }
    } else {
        { osLogSeverity, message -> kermit_darwin_log_with_type(logger, osLogSeverity, message) }
    }

    override fun log(osLogSeverity: os_log_type_t, message: String) {
        darwinLogFn(osLogSeverity, message)
    }
}
