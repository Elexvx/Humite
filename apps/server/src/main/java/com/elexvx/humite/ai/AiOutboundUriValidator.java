package com.elexvx.humite.ai;

import com.elexvx.humite.ai.AiMetadataService.DnsResolver;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.common.PublicNetworkAddressValidator;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import org.apache.hc.core5.net.InetAddressUtils;

/** Validates outbound AI endpoint URIs against SSRF, insecure schemes, and disallowed network targets. */
final class AiOutboundUriValidator {
    private static final int MIN_PORT = 1;
    private static final int MAX_PORT = 65535;

    private final DnsResolver dnsResolver;

    AiOutboundUriValidator(DnsResolver dnsResolver) {
        this.dnsResolver = dnsResolver;
    }

    void validate(URI uri) {
        if (uri == null) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.invalid");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ((!"http".equals(scheme) && !"https".equals(scheme)) || uri.getUserInfo() != null) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.scheme_or_credentials");
        }
        int port = uri.getPort();
        if (port != -1 && (port < MIN_PORT || port > MAX_PORT)) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.invalid_port");
        }
        String rawHost = uri.getHost();
        if (rawHost == null || rawHost.isBlank()) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.invalid_host");
        }
        String host = stripIpv6Brackets(rawHost);
        if (host.contains("%")) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.disallowed_host_format");
        }
        if (isIpLiteral(rawHost, host)) {
            validateIpLiteral(scheme, host);
            return;
        }
        if (looksLikeNonStandardNumericAddress(host)) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.disallowed_host_format");
        }
        if ("localhost".equalsIgnoreCase(host)) {
            validateLocalhost(host);
            return;
        }
        if (!"https".equals(scheme)) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.https_required");
        }
        validatePublicDomain(host);
    }

    static boolean isLoopbackHost(String rawHost) {
        if (rawHost == null || rawHost.isBlank()) {
            return false;
        }
        String trimmed = rawHost.strip();
        String host = stripIpv6Brackets(trimmed);
        if (host.contains("%")) {
            return false;
        }
        if ("localhost".equalsIgnoreCase(host)) {
            return true;
        }
        if (!isIpLiteral(trimmed, host)) {
            return false;
        }
        try {
            return InetAddress.getByName(host).isLoopbackAddress();
        } catch (UnknownHostException exception) {
            return false;
        }
    }

    static boolean isLocalBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(baseUrl.strip());
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return false;
            }
            return isLoopbackHost(uri.getHost());
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private void validateIpLiteral(String scheme, String host) {
        try {
            InetAddress address = InetAddress.getByName(host);
            if (address.isLoopbackAddress()) {
                return;
            }
            if (!"https".equals(scheme)) {
                throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.https_required");
            }
            PublicNetworkAddressValidator.validatePublicAddress(address);
        } catch (UnknownHostException exception) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.disallowed_target");
        }
    }

    private void validateLocalhost(String host) {
        if (dnsResolver == null) {
            return;
        }
        for (InetAddress address : resolveAddresses(
                host, "error.ai.base_url.localhost_unresolvable", "error.ai.base_url.localhost_unresolvable")) {
            if (!address.isLoopbackAddress()) {
                throw ApiException.localizedBadRequest(
                        "AI_BASE_URL_INVALID", "error.ai.base_url.localhost_non_loopback");
            }
        }
    }

    private void validatePublicDomain(String host) {
        if (dnsResolver == null) {
            return;
        }
        try {
            for (InetAddress address : resolveAddresses(
                    host, "error.ai.base_url.domain_unresolvable", "error.ai.base_url.domain_disallowed")) {
                validateHostnameAddress(address);
            }
        } catch (UnknownHostException exception) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", "error.ai.base_url.domain_disallowed");
        }
    }

    private InetAddress[] resolveAddresses(String host, String emptyKey, String failureKey) {
        try {
            InetAddress[] addresses = dnsResolver.resolve(host);
            if (addresses == null || addresses.length == 0) {
                throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", emptyKey);
            }
            return addresses;
        } catch (UnknownHostException exception) {
            throw ApiException.localizedBadRequest("AI_BASE_URL_INVALID", failureKey);
        }
    }

    private static void validateHostnameAddress(InetAddress address) throws UnknownHostException {
        if (isTunFakeIpAddress(address)) {
            return;
        }
        PublicNetworkAddressValidator.validatePublicAddress(address);
    }

    private static boolean isTunFakeIpAddress(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            return (bytes[0] & 255) == 198 && ((bytes[1] & 255) == 18 || (bytes[1] & 255) == 19);
        }
        if (bytes.length == 16) {
            for (int i = 0; i < 8; i++) {
                if (bytes[i] != 0) {
                    return false;
                }
            }
            if ((bytes[8] & 255) != 0xFF || (bytes[9] & 255) != 0xFF || bytes[10] != 0 || bytes[11] != 0) {
                return false;
            }
            return (bytes[12] & 255) == 198 && ((bytes[13] & 255) == 18 || (bytes[13] & 255) == 19);
        }
        return false;
    }

    private static boolean isIpLiteral(String rawHost, String bareHost) {
        boolean ipv6Literal = rawHost.startsWith("[")
                && rawHost.endsWith("]")
                && InetAddressUtils.isIPv6(bareHost);
        boolean ipv4Literal = !ipv6Literal && InetAddressUtils.isIPv4(bareHost);
        return ipv4Literal || ipv6Literal;
    }

    private static String stripIpv6Brackets(String host) {
        return host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
    }

    private static boolean looksLikeNonStandardNumericAddress(String host) {
        return host.matches("[0-9.]+")
                || host.matches("(?i)(?:0x[0-9a-f]+|[0-9]+)(?:\\.(?:0x[0-9a-f]+|[0-9]+))*");
    }
}
