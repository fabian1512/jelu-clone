package io.github.bayang.jelu.utils

import io.github.bayang.jelu.errors.JeluException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException

private val BLOCKED_HOSTS =
    listOf(
        "localhost",
        "127.0.0.1",
        "[::1]",
        "[0:0:0:0:0:0:0:1]",
        "0.0.0.0",
        "metadata.google.internal",
        "169.254.169.254",
    )

private val LOOPBACK_HOSTS = listOf("localhost", "127.0.0.1")

/**
 * Only internal endpoint the backend may download from itself (DNB cover proxy, see MetadataController).
 */
const val INTERNAL_COVER_PROXY_PATH = "/api/v1/dnb-cover/"

/**
 * Validates a URL before the server downloads from it (SSRF protection).
 *
 * @param internalPort port of this Jelu instance. Only when it is given, a loopback URL on exactly this port
 * pointing to [INTERNAL_COVER_PROXY_PATH] is allowed; every other loopback or private target is rejected.
 */
fun validateDownloadUrl(
    urlString: String,
    internalPort: Int? = null,
): URI {
    val uri =
        try {
            URI(urlString)
        } catch (e: Exception) {
            throw JeluException("Invalid download URL: ${e.message}")
        }
    val scheme = uri.scheme?.lowercase() ?: throw JeluException("Download URL must have a scheme")
    if (scheme != "http" && scheme != "https") {
        throw JeluException("Download URL must use http or https, got: $scheme")
    }
    val host = uri.host?.lowercase() ?: throw JeluException("Download URL must have a host")
    val path = uri.path ?: ""

    val isInternalApi =
        internalPort != null &&
            scheme == "http" &&
            host in LOOPBACK_HOSTS &&
            uri.port == internalPort &&
            path.startsWith(INTERNAL_COVER_PROXY_PATH) &&
            !path.contains("..")
    if (isInternalApi) {
        return uri
    }

    if (host in BLOCKED_HOSTS) {
        throw JeluException("Download to local/private host is not allowed: $host")
    }
    if (host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost")) {
        throw JeluException("Download to local/internal host is not allowed: $host")
    }
    val addresses =
        try {
            InetAddress.getAllByName(host)
        } catch (e: UnknownHostException) {
            throw JeluException("Download URL host cannot be resolved: $host")
        }
    // every resolved address must be public, otherwise a host with several A/AAAA records could slip through
    addresses.firstOrNull { isPrivateOrReserved(it) }?.let {
        throw JeluException("Download to private/reserved address is not allowed: ${it.hostAddress}")
    }
    return uri
}

fun isPrivateOrReserved(addr: InetAddress): Boolean {
    if (addr.isAnyLocalAddress ||
        addr.isLoopbackAddress ||
        addr.isLinkLocalAddress ||
        addr.isSiteLocalAddress ||
        addr.isMulticastAddress
    ) {
        return true
    }
    val bytes = addr.address
    if (addr is Inet4Address) {
        val first = bytes[0].toInt() and 0xFF
        val second = bytes[1].toInt() and 0xFF
        // 100.64.0.0/10 carrier-grade NAT, 0.0.0.0/8 "this network"
        return (first == 100 && second in 64..127) || first == 0
    }
    if (addr is Inet6Address) {
        // fc00::/7 unique local addresses (IPv6 counterpart of private ranges)
        return (bytes[0].toInt() and 0xFE) == 0xFC
    }
    return false
}
