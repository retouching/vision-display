/*
 * Copyright 2026 retouching
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package party.maigo.visiondisplay.media.url;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

/**
 * Enforces S1 (scheme and userinfo), S16 (exact host allow-lists) and S2 (public IPv4/IPv6 address filtering by raw
 * bytes) before every outbound HTTP request and redirect hop.
 *
 * <p>No production switch bypasses these checks (S18). Unit tests inject a host resolver and address predicate through
 * the package-private constructor.
 */
final class AddressFilter {
    private static final List<AddressRange> REFUSED_V4 = AddressRange.all(
            "0.0.0.0/8",
            "10.0.0.0/8",
            "100.64.0.0/10",
            "127.0.0.0/8",
            "168.63.129.16/32",
            "169.254.0.0/16",
            "172.16.0.0/12",
            "192.0.0.0/24",
            "192.0.2.0/24",
            "192.88.99.0/24",
            "192.168.0.0/16",
            "198.18.0.0/15",
            "198.51.100.0/24",
            "203.0.113.0/24",
            "224.0.0.0/4",
            "240.0.0.0/4");
    private static final AddressRange GLOBAL_V6 = AddressRange.of("2000::/3");
    private static final List<AddressRange> REFUSED_V6 =
            AddressRange.all("2001::/23", "2001:db8::/32", "2002::/16", "3fff::/20");

    private final Function<String, List<InetAddress>> hostResolver;
    private final Predicate<InetAddress> addressCheck;

    /** Creates the production address filter backed by the JDK DNS resolver and strict public-address checks. */
    AddressFilter() {
        this(AddressFilter::resolveAll, AddressFilter::isPublic);
    }

    AddressFilter(Function<String, List<InetAddress>> hostResolver, Predicate<InetAddress> addressCheck) {
        this.hostResolver = Objects.requireNonNull(hostResolver, "hostResolver");
        this.addressCheck = Objects.requireNonNull(addressCheck, "addressCheck");
    }

    /**
     * Returns whether {@code address} is a public IPv4 or IPv6 address according to S2.
     *
     * @param address the resolved address
     * @return {@code true} if the address is public
     */
    static boolean isPublic(InetAddress address) {
        Objects.requireNonNull(address, "address");
        byte[] bytes = address.getAddress();

        return switch (bytes.length) {
            case 4 -> noneContains(REFUSED_V4, bytes);
            case 16 -> GLOBAL_V6.contains(bytes) && noneContains(REFUSED_V6, bytes);
            default -> false;
        };
    }

    /**
     * Validates {@code target} against S1, S16 and S2 using {@code settings}, returning the normalised host name.
     *
     * @param target the URI to check
     * @param settings active URL settings
     * @return the normalised host name
     * @throws SourceRefusedException if the scheme, userinfo, host list or resolved address is refused
     * @throws SourceLoadException if DNS resolution fails
     */
    String check(URI target, UrlSettings settings) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(settings, "settings");

        String scheme = target.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw new SourceRefusedException("url refused: scheme is neither http nor https");
        }
        if (target.getRawUserInfo() != null) {
            throw new SourceRefusedException("url refused: user information is not allowed");
        }

        String rawHost = target.getHost();
        if (rawHost == null || rawHost.isEmpty()) {
            throw new SourceRefusedException("url refused: missing host");
        }

        String normalizedHost = normalizeUriHost(rawHost);
        boolean internalAllowed = settings.allowedInternalHosts().contains(normalizedHost);

        if (!internalAllowed) {
            if (!settings.allowedHosts().isEmpty() && !settings.allowedHosts().contains(normalizedHost)) {
                throw new SourceRefusedException("url refused: host is not in allowed-hosts");
            }
        }

        List<InetAddress> addresses = hostResolver.apply(normalizedHost);
        if (addresses.isEmpty()) {
            throw new SourceRefusedException("url refused: host has no address");
        }

        if (!internalAllowed) {
            for (InetAddress address : addresses) {
                if (!addressCheck.test(address)) {
                    throw new SourceRefusedException("url refused: host resolves to a non-public address");
                }
            }
        }

        return normalizedHost;
    }

    private static String normalizeUriHost(String rawHost) {
        if (rawHost.startsWith("[") && rawHost.endsWith("]")) {
            return rawHost.substring(1, rawHost.length() - 1).toLowerCase(java.util.Locale.ROOT);
        }

        try {
            return UrlSettings.normalizeHost(rawHost);
        } catch (IllegalArgumentException invalid) {
            throw new SourceRefusedException("url refused: invalid host name");
        }
    }

    private static List<InetAddress> resolveAll(String host) {
        try {
            return List.of(InetAddress.getAllByName(host));
        } catch (UnknownHostException missing) {
            throw new SourceLoadException("url unreachable: host could not be resolved", missing);
        }
    }

    private static boolean noneContains(List<AddressRange> ranges, byte[] candidate) {
        for (AddressRange range : ranges) {
            if (range.contains(candidate)) {
                return false;
            }
        }

        return true;
    }
}
