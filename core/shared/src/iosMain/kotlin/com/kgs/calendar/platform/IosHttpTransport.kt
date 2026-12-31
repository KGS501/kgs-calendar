package com.kgs.calendar.platform

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableData
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorBadURL
import platform.Foundation.NSURLErrorCannotFindHost
import platform.Foundation.NSURLErrorDNSLookupFailed
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorTimedOut
import platform.Foundation.NSURLErrorUnsupportedURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseCancel
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.appendData
import platform.Foundation.create
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [HttpTransport] over NSURLSession. Redirects are followed here with OkHttp's rules (the Android
 * client), and nothing is cached, so conditional requests see their 304s.
 */
class IosHttpTransport(
    private val timeoutSeconds: Double = 30.0,
    private val maxRedirects: Int = 20,
) : HttpTransport {
    private val delegate = SessionDelegate()

    private val session: NSURLSession by lazy {
        val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration
        configuration.setURLCache(null)
        configuration.setRequestCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
        configuration.setTimeoutIntervalForRequest(timeoutSeconds)
        configuration.setHTTPShouldSetCookies(false)
        NSURLSession.sessionWithConfiguration(configuration, delegate, null)
    }

    override suspend fun execute(request: HttpRequest): HttpResponse =
        withTimeoutOrNull(request.totalTimeoutMillis) { executeFollowingRedirects(request) }
            ?: throw SocketTimeoutException("The request took longer than ${request.totalTimeoutMillis / 1000} s.")

    private suspend fun executeFollowingRedirects(request: HttpRequest): HttpResponse {
        var current = request
        repeat(maxRedirects + 1) {
            val response = executeOnce(current)
            if (!request.followRedirects) return response
            val location = response.header("Location")
            if (response.code !in setOf(300, 301, 302, 303, 307, 308) || location.isNullOrBlank()) return response
            current = followUp(current, response.code, resolveUri(response.url, location))
        }
        throw IOException("Too many follow-up requests: ${maxRedirects + 1}")
    }

    private fun followUp(previous: HttpRequest, code: Int, target: String): HttpRequest {
        val targetScheme = parseUri(target).scheme?.lowercase()
        if (targetScheme !in SUPPORTED_SCHEMES) {
            throw IOException("Refusing redirect to unsupported scheme")
        }
        val method = previous.method
        val keepsBody = method == "PROPFIND" || code == 307 || code == 308
        val toGet = method != "PROPFIND" && method != "GET" && method != "HEAD" && code != 307 && code != 308
        var headers = previous.headers
        if (toGet || !keepsBody) headers = headers.filterNot { (name, _) ->
            name.equals("Content-Type", true) || name.equals("Content-Length", true) || name.equals("Transfer-Encoding", true)
        }
        // Credentials stay only with the exact origin (scheme, host, effective port) they were meant for.
        if (!sameHttpOrigin(previous.url, target)) {
            headers = headers.filterNot { it.first.equals("Authorization", true) }
        }
        return HttpRequest(
            method = if (toGet) "GET" else method,
            url = target,
            headers = headers,
            body = if (keepsBody && !toGet) previous.body else null,
            contentType = if (keepsBody && !toGet) previous.contentType else null,
            maxResponseBytes = previous.maxResponseBytes,
            totalTimeoutMillis = previous.totalTimeoutMillis,
        )
    }

    private suspend fun executeOnce(request: HttpRequest): HttpResponse {
        val url = NSURL.URLWithString(request.url) ?: throw MalformedURLException("Invalid URL: ${request.url}")
        if (parseUri(request.url).scheme?.lowercase() !in SUPPORTED_SCHEMES || url.scheme?.lowercase() !in SUPPORTED_SCHEMES) {
            throw MalformedURLException("Unsupported URL scheme")
        }
        val nsRequest = NSMutableURLRequest.requestWithURL(url)
        nsRequest.setHTTPMethod(request.method)
        nsRequest.setTimeoutInterval(timeoutSeconds)
        nsRequest.setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
        request.headers.forEach { (name, value) -> nsRequest.setValue(value, forHTTPHeaderField = name) }
        if (request.contentType != null && request.header("Content-Type") == null) {
            nsRequest.setValue(request.contentType, forHTTPHeaderField = "Content-Type")
        }
        request.body?.let { nsRequest.setHTTPBody(it.toNSData()) }
        return suspendCancellableCoroutine { continuation ->
            val task: NSURLSessionDataTask = session.dataTaskWithRequest(nsRequest)
            val pending = PendingTask(
                requestUrl = request.url,
                maxResponseBytes = request.maxResponseBytes,
                continuation = continuation,
            )
            delegate.register(task.taskIdentifier, pending)
            continuation.invokeOnCancellation {
                delegate.cancel(task.taskIdentifier)
                task.cancel()
            }
            if (continuation.isActive) {
                task.resume()
            }
        }
    }

    private class PendingTask(
        val requestUrl: String,
        val maxResponseBytes: Long,
        val continuation: CancellableContinuation<HttpResponse>,
    ) {
        val lock = KgsLock()
        val buffer = NSMutableData()
        var response: NSURLResponse? = null
        var totalBytes: Long = 0L
        var tooLarge: Boolean = false
        var finished: Boolean = false

        fun resumeOnce(value: HttpResponse) {
            val shouldResume = lock.withLock {
                if (finished) false else {
                    finished = true
                    true
                }
            }
            if (shouldResume && continuation.isActive) {
                continuation.resume(value)
            }
        }

        fun failOnce(error: Throwable) {
            val shouldResume = lock.withLock {
                if (finished) false else {
                    finished = true
                    true
                }
            }
            if (shouldResume && continuation.isActive) {
                continuation.resumeWithException(error)
            }
        }
    }

    /**
     * Stops NSURLSession's own redirect handling so [execute] can apply OkHttp's rules, and
     * streams response chunks so oversized bodies are aborted before they fill memory.
     */
    private class SessionDelegate : NSObject(), NSURLSessionDataDelegateProtocol {
        private val tasks = LockedMap<ULong, PendingTask>()

        fun register(taskId: ULong, pending: PendingTask) {
            tasks[taskId] = pending
        }

        fun cancel(taskId: ULong) {
            val pending = tasks.remove(taskId) ?: return
            pending.lock.withLock {
                pending.finished = true
                pending.buffer.setLength(0uL)
            }
        }

        override fun URLSession(
            session: NSURLSession,
            task: NSURLSessionTask,
            willPerformHTTPRedirection: NSHTTPURLResponse,
            newRequest: NSURLRequest,
            completionHandler: (NSURLRequest?) -> Unit,
        ) {
            tasks[task.taskIdentifier]?.let { pending ->
                pending.lock.withLock {
                    if (!pending.finished) {
                        pending.response = willPerformHTTPRedirection
                    }
                }
            }
            completionHandler(null)
        }

        override fun URLSession(
            session: NSURLSession,
            dataTask: NSURLSessionDataTask,
            didReceiveResponse: NSURLResponse,
            completionHandler: (NSURLSessionResponseDisposition) -> Unit,
        ) {
            val pending = tasks[dataTask.taskIdentifier]
            if (pending == null) {
                completionHandler(NSURLSessionResponseCancel)
                return
            }
            val expected = didReceiveResponse.expectedContentLength
            val tooLarge = pending.lock.withLock {
                if (pending.finished) return@withLock null
                pending.response = didReceiveResponse
                if (expected > pending.maxResponseBytes) {
                    pending.tooLarge = true
                    pending.buffer.setLength(0uL)
                    true
                } else {
                    false
                }
            }
            when (tooLarge) {
                null -> completionHandler(NSURLSessionResponseCancel)
                true -> {
                    tasks.remove(dataTask.taskIdentifier)
                    completionHandler(NSURLSessionResponseCancel)
                    pending.failOnce(ResponseTooLargeException(pending.maxResponseBytes))
                }
                false -> completionHandler(NSURLSessionResponseAllow)
            }
        }

        override fun URLSession(
            session: NSURLSession,
            dataTask: NSURLSessionDataTask,
            didReceiveData: NSData,
        ) {
            val pending = tasks[dataTask.taskIdentifier] ?: return
            val chunkLen = didReceiveData.length
            val exceeded = pending.lock.withLock {
                if (pending.finished || pending.tooLarge) return@withLock false
                val maxBytes = pending.maxResponseBytes.coerceAtLeast(0L)
                if (chunkLen > maxBytes.toULong() || pending.totalBytes > maxBytes - chunkLen.toLong()) {
                    pending.tooLarge = true
                    pending.buffer.setLength(0uL)
                    true
                } else {
                    pending.buffer.appendData(didReceiveData)
                    pending.totalBytes += chunkLen.toLong()
                    false
                }
            }
            if (exceeded) {
                tasks.remove(dataTask.taskIdentifier)
                dataTask.cancel()
                pending.failOnce(ResponseTooLargeException(pending.maxResponseBytes))
            }
        }

        override fun URLSession(
            session: NSURLSession,
            task: NSURLSessionTask,
            didCompleteWithError: NSError?,
        ) {
            val pending = tasks.remove(task.taskIdentifier) ?: return
            try {
                val outcome: Result<HttpResponse> = pending.lock.withLock {
                    if (pending.finished) return@withLock null
                    val response = pending.response ?: task.response
                    when {
                        pending.tooLarge -> Result.failure(ResponseTooLargeException(pending.maxResponseBytes))
                        didCompleteWithError != null -> Result.failure(didCompleteWithError.toIoException())
                        response !is NSHTTPURLResponse -> Result.failure(IOException("No HTTP response"))
                        else -> {
                            val bytes = pending.buffer.toByteArray()
                            pending.buffer.setLength(0uL)
                            if (bytes.size.toLong() > pending.maxResponseBytes) {
                                Result.failure(ResponseTooLargeException(pending.maxResponseBytes))
                            } else {
                                @Suppress("UNCHECKED_CAST")
                                val headers = (response.allHeaderFields as Map<Any?, Any?>).map { (k, v) -> k.toString() to v.toString() }
                                Result.success(
                                    HttpResponse(
                                        code = response.statusCode.toInt(),
                                        headers = headers,
                                        body = bytes,
                                        url = response.URL?.absoluteString ?: pending.requestUrl,
                                    ),
                                )
                            }
                        }
                    }
                } ?: return
                outcome.fold(pending::resumeOnce, pending::failOnce)
            } catch (error: Throwable) {
                pending.failOnce(error)
            }
        }
    }

    private companion object {
        val SUPPORTED_SCHEMES = setOf("http", "https")
    }
}

private fun sameHttpOrigin(first: String, second: String): Boolean {
    val a = first.toHttpUrlOrNull() ?: return false
    val b = second.toHttpUrlOrNull() ?: return false
    return a.scheme == b.scheme && a.host == b.host && a.port == b.port
}

private fun NSError.toIoException(): IOException {
    val message = localizedDescription
    if (domain == NSURLErrorDomain) {
        when (code) {
            NSURLErrorCannotFindHost, NSURLErrorDNSLookupFailed -> return UnknownHostException(message)
            NSURLErrorTimedOut -> return SocketTimeoutException(message)
            NSURLErrorBadURL, NSURLErrorUnsupportedURL -> return MalformedURLException(message)
        }
    }
    return IOException(message)
}

fun ByteArray.toNSData(): NSData = if (isEmpty()) NSData() else usePinned { pinned ->
    NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
}

fun NSData.toByteArray(): ByteArray {
    require(length <= Int.MAX_VALUE.toULong()) { "NSData too large ($length bytes)" }
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    val result = ByteArray(size)
    result.usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    return result
}

actual fun platformHttpTransport(connectTimeoutSeconds: Long, readTimeoutSeconds: Long): HttpTransport =
    IosHttpTransport(timeoutSeconds = maxOf(connectTimeoutSeconds, readTimeoutSeconds).toDouble())
