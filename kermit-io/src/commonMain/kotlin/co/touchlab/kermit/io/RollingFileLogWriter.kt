/*
 * Copyright (c) 2024 Touchlab
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the specific language governing permissions and limitations under the License.
 */

@file:OptIn(ExperimentalTime::class)

package co.touchlab.kermit.io

import co.touchlab.kermit.DefaultFormatter
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Message
import co.touchlab.kermit.MessageStringFormatter
import co.touchlab.kermit.Severity
import co.touchlab.kermit.Tag
import kotlin.math.max
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.datetime.format
import kotlinx.datetime.format.DateTimeComponents
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.Sink
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeString

/**
 * Implements a log writer that writes log messages to a rolling file.
 *
 * It also deletes old log files when the maximum number of log files is reached. We simply keep approximately
 * [RollingFileLogWriterConfig.rollOnSize] bytes in each log file, and delete the oldest file when we have more than
 * [RollingFileLogWriterConfig.maxLogFiles].
 *
 * Formatting is governed by the passed [MessageStringFormatter], but we do prepend a timestamp by default. Turn this off via
 * [RollingFileLogWriterConfig.prependTimestamp]
 *
 * Writes to the file are done by a different coroutine. The main reason for this is to make writes to the log file sink thread-safe, and
 * so that file rolling can be performed without additional synchronization or locking. Log messages reach that coroutine through a channel
 * that buffers up to [LOGGING_CHANNEL_CAPACITY] of them, so logging threads normally hand a message off and return without waiting for the
 * I/O. Once that buffer is full, logging threads block until the writer catches up, which keeps memory bounded and limits how many messages
 * can be lost if the process dies. Threads that have already been interrupted are never blocked -- see [sendBlockingUnlessInterrupted].
 *
 * The recommended way to obtain the logPath on Android is:
 * ```kotlin
 * Path(context.filesDir.path)
 * ```
 *
 * and on iOS this will return the application's sandboxed document directory:
 * ```kotlin
 * (NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).last() as NSURL).path!!
 * ```
 *
 * However, you can use any path that is writable by the application. This would generally be implemented by platform-specific code.
 *
 * ## iOS background logging
 *
 * On iOS, files created may inherit the `NSFileProtectionComplete` data protection class. This prevents any file access while the device is
 * locked, causing log writes to fail with an `IOException` when your app runs in the background on a locked device.
 *
 * If you need to write logs while the device is locked (e.g. during background tasks), set the file protection attribute on your log
 * directory to `NSFileProtectionCompleteUntilFirstUserAuthentication` before creating the writer. This allows file access after the first
 * unlock following a reboot:
 * ```swift
 * try FileManager.default.setAttributes(
 *   [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication],
 *   ofItemAtPath: logDirectoryPath
 * )
 * ```
 *
 * When file access is unavailable (e.g. device locked with default protection), `RollingFileLogWriter` will suppress the error and discard
 * log messages until access is restored, rather than crashing.
 */
open class RollingFileLogWriter(
    private val config: RollingFileLogWriterConfig,
    private val clock: Clock,
    private val messageStringFormatter: MessageStringFormatter = DefaultFormatter,
    private val fileSystem: FileSystem = SystemFileSystem,
) : LogWriter() {
    constructor(
        config: RollingFileLogWriterConfig,
        messageStringFormatter: MessageStringFormatter = DefaultFormatter,
        fileSystem: FileSystem = SystemFileSystem,
    ) : this(config, Clock.System, messageStringFormatter, fileSystem)

    @OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
    private val coroutineScope = CoroutineScope(
        newSingleThreadContext("RollingFileLogWriter") +
            SupervisorJob() +
            CoroutineName("RollingFileLogWriter") +
            CoroutineExceptionHandler { _, throwable ->
                // can't log it, we're the logger -- print to standard error
                println("RollingFileLogWriter: Uncaught exception in writer coroutine")
                throwable.printStackTrace()
            },
    )

    private val loggingChannel: Channel<Buffer> = Channel(capacity = LOGGING_CHANNEL_CAPACITY)

    init {
        coroutineScope.launch {
            writer()
        }
    }

    override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
        bufferLog(formatMessage(severity, Tag(tag), Message(message), throwable))
    }

    /**
     * Queues an already formatted log entry to be written to the log file, prefixed with a timestamp when
     * [RollingFileLogWriterConfig.prependTimestamp] is enabled and followed by a newline. Subclasses can use this to write
     * entries with a custom format. Blocks only when the internal buffer is full, see [RollingFileLogWriter].
     */
    protected fun bufferLog(message: String) {
        val log = buildString {
            if (config.prependTimestamp) {
                append(clock.now().format(DateTimeComponents.Formats.ISO_DATE_TIME_OFFSET))
                append(" ")
            }
            appendLine(message)
        }
        loggingChannel.sendBlockingUnlessInterrupted(Buffer().apply { writeString(log) })
    }

    private fun formatMessage(severity: Severity, tag: Tag?, message: Message, throwable: Throwable?): String =
        messageStringFormatter.formatMessage(severity, if (config.logTag) tag else null, message, throwable)

    private fun shouldRollLogs(currentSize: Long, logFilePath: Path): Boolean =
        max(currentSize, fileSizeOrZero(logFilePath)) > config.rollOnSize

    private fun rollLogs() {
        if (fileSystem.exists(pathForLogIndex(config.maxLogFiles - 1))) {
            fileSystem.delete(pathForLogIndex(config.maxLogFiles - 1))
        }
        (0..<(config.maxLogFiles - 1)).reversed().forEach {
            val sourcePath = pathForLogIndex(it)
            val targetPath = pathForLogIndex(it + 1)
            if (fileSystem.exists(sourcePath)) {
                try {
                    fileSystem.atomicMove(sourcePath, targetPath)
                } catch (e: IOException) {
                    // we can't log it, we're the logger -- print to standard error
                    println(
                        "RollingFileLogWriter: Failed to roll log file $sourcePath to $targetPath (sourcePath exists=${
                            fileSystem.exists(
                                sourcePath,
                            )
                        })",
                    )
                    e.printStackTrace()
                }
            }
        }
    }

    private fun pathForLogIndex(index: Int): Path =
        Path(config.logFilePath, if (index == 0) "${config.logFileName}.log" else "${config.logFileName}-$index.log")

    private suspend fun writer() {
        val logFilePath = pathForLogIndex(0)

        fun createNewLogSink(): Sink = fileSystem
            .sink(logFilePath, append = true)
            .buffered()

        var currentLogSink: Sink? = null
        // Track file size internally to avoid relying on filesystem metadata, which can be
        // stale on Windows while a write handle is open.
        var currentFileSize = fileSizeOrZero(logFilePath)

        // Tracks whether we are currently in an error state to avoid spamming on every write
        var ioErrorActive = false

        while (currentCoroutineContext().isActive) {
            // wait for data to be available, flush periodically
            val result = loggingChannel.receiveCatching()

            try {
                // check if logs need rolling
                if (shouldRollLogs(currentFileSize, logFilePath)) {
                    currentLogSink?.close()
                    rollLogs()
                    currentLogSink = createNewLogSink()
                    currentFileSize = 0
                }

                if (currentLogSink == null) {
                    currentLogSink = createNewLogSink()
                }

                val data = result.getOrNull()
                val bytesWritten = data?.size ?: 0
                data?.transferTo(currentLogSink)
                currentFileSize += bytesWritten

                // we could improve performance by flushing less frequently at the cost of potential data loss,
                // but this is a safe default
                currentLogSink.flush()

                if (ioErrorActive) {
                    println("RollingFileLogWriter: Log file access restored")
                    ioErrorActive = false
                }
            } catch (e: IOException) {
                // On iOS, file I/O fails when the device is locked and the app is in the background
                // (see NSFileProtectionComplete). We catch the exception here to keep the writer
                // coroutine alive so that logging can resume once file access is restored.
                if (!ioErrorActive) {
                    println("RollingFileLogWriter: IOException writing to log file, some logs may be lost: ${e.message}")
                    e.printStackTrace()
                    ioErrorActive = true
                }
                try {
                    currentLogSink?.close()
                } catch (_: IOException) {
                    // ignore close failure
                }
                currentLogSink = null
                currentFileSize = fileSizeOrZero(logFilePath)
            }
        }

        currentLogSink?.close()
    }

    private fun fileSizeOrZero(path: Path) = fileSystem.metadataOrNull(path)?.size ?: 0
}

/**
 * How many log messages [RollingFileLogWriter] buffers before logging threads have to wait for the writer coroutine to catch up.
 */
internal const val LOGGING_CHANNEL_CAPACITY = 64
