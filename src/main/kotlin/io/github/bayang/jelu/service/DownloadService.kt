package io.github.bayang.jelu.service

import io.github.bayang.jelu.errors.JeluException
import io.github.bayang.jelu.utils.imageName
import io.github.bayang.jelu.utils.validateDownloadUrl
import io.github.oshai.kotlinlogging.KotlinLogging
import org.apache.commons.io.FilenameUtils
import org.springframework.boot.autoconfigure.web.ServerProperties
import org.springframework.stereotype.Service
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI

private val logger = KotlinLogging.logger {}

private const val CONNECT_TIMEOUT_MS = 10_000
private const val READ_TIMEOUT_MS = 30_000
private const val MAX_DOWNLOAD_BYTES = 50L * 1024 * 1024
private const val BUFFER_SIZE = 8 * 1024
private const val MAX_REDIRECTS = 5

@Service
class DownloadService(
    private val serverProperties: ServerProperties,
) {
    fun download(
        sourceUrl: String,
        title: String,
        bookId: String,
        targetFolder: String,
    ): String {
        var targetFile: File? = null
        try {
            val uri = validateDownloadUrl(sourceUrl, serverProperties.port)
            logger.debug { "downloading ${uri.path} file ${uri.host}" }
            val conn = openFollowingValidatedRedirects(uri)
            try {
                val contentLength = conn.contentLengthLong
                if (contentLength > MAX_DOWNLOAD_BYTES) {
                    throw JeluException("Download rejected: content length $contentLength exceeds maximum ${MAX_DOWNLOAD_BYTES}b")
                }
                val filename: String = imageName(title, bookId, FilenameUtils.getExtension(uri.path))
                val file = File(targetFolder, filename)
                targetFile = file
                conn.inputStream.use { input ->
                    FileOutputStream(file).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var totalBytes = 0L
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            totalBytes += bytesRead
                            if (totalBytes > MAX_DOWNLOAD_BYTES) {
                                throw JeluException("Download exceeded maximum size of ${MAX_DOWNLOAD_BYTES}b")
                            }
                            output.write(buffer, 0, bytesRead)
                        }
                    }
                }
                return filename
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            // do not leave a truncated image behind
            targetFile?.delete()
            logger.error { "failed to download file from $sourceUrl: ${e.message}" }
            throw e
        }
    }

    /**
     * Follows redirects manually so that every target is validated again: automatic redirects
     * would let a public URL forward the server to an internal address.
     */
    private fun openFollowingValidatedRedirects(start: URI): HttpURLConnection {
        var current = start
        repeat(MAX_REDIRECTS + 1) {
            val conn = current.toURL().openConnection() as HttpURLConnection
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "jelu-app")
            conn.connect()
            val responseCode = conn.responseCode
            if (responseCode in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw JeluException("Redirect without location for $current")
                }
                current = validateDownloadUrl(current.resolve(location).toString(), serverProperties.port)
                logger.debug { "following redirect to ${current.host}${current.path}" }
                return@repeat
            }
            if (responseCode !in 200..299) {
                conn.disconnect()
                throw JeluException("Download failed with HTTP $responseCode for $current")
            }
            return conn
        }
        throw JeluException("Too many redirects for $start")
    }
}
