package com.elexvx.humite.common;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Shared SSRF defense primitive rejecting loopback, link-local, RFC1918 site-local,
 * CGNAT (100.64/10), benchmark/Fake-IP (198.18/15), unique-local (fc00::/7),
 * documentation/Teredo, unspecified, and multicast IPv4/IPv6 addresses.
 */
public final class PublicNetworkAddressValidator {
    private PublicNetworkAddressValidator() {}

    public static void validatePublicAddress(InetAddress address) throws UnknownHostException {
        byte[] b = address.getAddress();
        boolean blockedIpv6 = b.length == 16
                && ((b[0] & 0xfe) == 0xfc
                        || b[0] == 0
                        || ((b[0] & 255) == 0x20 && (b[1] & 255) == 1 && b[2] == 0));
        boolean blockedIpv4 = b.length == 4
                && ((b[0] & 255) == 0
                        || (b[0] & 255) >= 224
                        || ((b[0] & 255) == 100 && (b[1] & 255) >= 64 && (b[1] & 255) <= 127)
                        || ((b[0] & 255) == 198 && ((b[1] & 255) == 18 || (b[1] & 255) == 19)));
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()
                || blockedIpv6
                || blockedIpv4) {
            throw new UnknownHostException("Only public addresses are allowed");
        }
    }
}
