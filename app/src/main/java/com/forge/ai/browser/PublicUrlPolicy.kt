package com.forge.ai.browser

import okhttp3.Dns
import java.net.InetAddress
import java.net.URI

object PublicUrlPolicy {
    fun isPublicAddress(address: InetAddress): Boolean {
        val bytes = address.address
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 255
            val b = bytes[1].toInt() and 255
            if (a == 0 || a >= 224 || a == 100 && b in 64..127 || a == 169 && b == 254 ||
                a == 192 && b == 0 || a == 198 && b in 18..19) return false
        } else if (bytes.size == 16) {
            val a = bytes[0].toInt() and 255
            if (a and 0xfe == 0xfc || a == 0) return false
            // IPv4-mapped IPv6 is subject to IPv4 restrictions too.
            if (bytes.take(10).all { it == 0.toByte() } && bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()) {
                return isPublicAddress(InetAddress.getByAddress(bytes.copyOfRange(12, 16)))
            }
        }
        return true
    }

    fun validate(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase() != "https" || uri.rawUserInfo != null || uri.host.isNullOrBlank()) return false
        val host = uri.host.lowercase().trimEnd('.')
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) return false
        return runCatching { InetAddress.getAllByName(host).let { it.isNotEmpty() && it.all(::isPublicAddress) } }.getOrDefault(false)
    }

    val checkedDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = InetAddress.getAllByName(hostname).toList()
            if (addresses.isEmpty() || addresses.any { !isPublicAddress(it) }) throw java.net.UnknownHostException("Unsafe destination")
            return addresses
        }
    }
}
