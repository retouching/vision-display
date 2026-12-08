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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

final class UrlFilterTest {
    @ParameterizedTest
    @MethodSource("ipv4RangeBoundaries")
    void checksEveryRefusedIpv4RangeAndItsNeighbours(String address, boolean expectedPublic)
            throws UnknownHostException {
        InetAddress parsed = InetAddress.getByName(address);

        assertThat(AddressFilter.isPublic(parsed))
                .as("IPv4 %s public=%s", address, expectedPublic)
                .isEqualTo(expectedPublic);
    }

    static Stream<Arguments> ipv4RangeBoundaries() {
        return Stream.of(
                // 0.0.0.0/8
                Arguments.of("0.0.0.0", false),
                Arguments.of("0.255.255.255", false),
                Arguments.of("1.0.0.0", true),
                // 10.0.0.0/8
                Arguments.of("9.255.255.255", true),
                Arguments.of("10.0.0.0", false),
                Arguments.of("10.255.255.255", false),
                Arguments.of("11.0.0.0", true),
                // 100.64.0.0/10 (CGNAT)
                Arguments.of("100.63.255.255", true),
                Arguments.of("100.64.0.0", false),
                Arguments.of("100.127.255.255", false),
                Arguments.of("100.128.0.0", true),
                // 127.0.0.0/8 (loopback)
                Arguments.of("126.255.255.255", true),
                Arguments.of("127.0.0.0", false),
                Arguments.of("127.255.255.255", false),
                Arguments.of("128.0.0.0", true),
                // 168.63.129.16/32 (Azure platform)
                Arguments.of("168.63.129.15", true),
                Arguments.of("168.63.129.16", false),
                Arguments.of("168.63.129.17", true),
                // 169.254.0.0/16 (link-local & cloud metadata)
                Arguments.of("169.253.255.255", true),
                Arguments.of("169.254.0.0", false),
                Arguments.of("169.254.169.254", false),
                Arguments.of("169.254.255.255", false),
                Arguments.of("169.255.0.0", true),
                // 172.16.0.0/12
                Arguments.of("172.15.255.255", true),
                Arguments.of("172.16.0.0", false),
                Arguments.of("172.31.255.255", false),
                Arguments.of("172.32.0.0", true),
                // 192.0.0.0/24
                Arguments.of("191.255.255.255", true),
                Arguments.of("192.0.0.0", false),
                Arguments.of("192.0.0.255", false),
                Arguments.of("192.0.1.0", true),
                // 192.0.2.0/24
                Arguments.of("192.0.1.255", true),
                Arguments.of("192.0.2.0", false),
                Arguments.of("192.0.2.255", false),
                Arguments.of("192.0.3.0", true),
                // 192.88.99.0/24
                Arguments.of("192.88.98.255", true),
                Arguments.of("192.88.99.0", false),
                Arguments.of("192.88.99.255", false),
                Arguments.of("192.88.100.0", true),
                // 192.168.0.0/16
                Arguments.of("192.167.255.255", true),
                Arguments.of("192.168.0.0", false),
                Arguments.of("192.168.255.255", false),
                Arguments.of("192.169.0.0", true),
                // 198.18.0.0/15
                Arguments.of("198.17.255.255", true),
                Arguments.of("198.18.0.0", false),
                Arguments.of("198.19.255.255", false),
                Arguments.of("198.20.0.0", true),
                // 198.51.100.0/24
                Arguments.of("198.51.99.255", true),
                Arguments.of("198.51.100.0", false),
                Arguments.of("198.51.100.255", false),
                Arguments.of("198.51.101.0", true),
                // 203.0.113.0/24
                Arguments.of("203.0.112.255", true),
                Arguments.of("203.0.113.0", false),
                Arguments.of("203.0.113.255", false),
                Arguments.of("203.0.114.0", true),
                // 224.0.0.0/4 & 240.0.0.0/4
                Arguments.of("223.255.255.255", true),
                Arguments.of("224.0.0.0", false),
                Arguments.of("239.255.255.255", false),
                Arguments.of("240.0.0.0", false),
                Arguments.of("255.255.255.255", false));
    }

    @ParameterizedTest
    @MethodSource("ipv6RangeBoundaries")
    void checksEveryIpv6GlobalAndRefusedRangeAndItsNeighbours(String address, boolean expectedPublic)
            throws UnknownHostException {
        InetAddress parsed = InetAddress.getByName(address);

        assertThat(AddressFilter.isPublic(parsed))
                .as("IPv6 %s public=%s", address, expectedPublic)
                .isEqualTo(expectedPublic);
    }

    static Stream<Arguments> ipv6RangeBoundaries() {
        return Stream.of(
                // Unspecified, loopback, NAT64, ULA, link-local, multicast
                Arguments.of("::", false),
                Arguments.of("::1", false),
                Arguments.of("64:ff9b::1", false),
                Arguments.of("fc00::1", false),
                Arguments.of("fdff:ffff:ffff:ffff:ffff:ffff:ffff:ffff", false),
                Arguments.of("fe80::1", false),
                Arguments.of("ff02::1", false),
                // 2000::/3 boundaries
                Arguments.of("1fff:ffff:ffff:ffff:ffff:ffff:ffff:ffff", false),
                Arguments.of("2000::", true),
                Arguments.of("2000:ffff:ffff:ffff:ffff:ffff:ffff:ffff", true),
                Arguments.of("3ffe:ffff:ffff:ffff:ffff:ffff:ffff:ffff", true),
                Arguments.of("4000::", false),
                // 2001::/23
                Arguments.of("2001::", false),
                Arguments.of("2001:1ff:ffff:ffff:ffff:ffff:ffff:ffff", false),
                Arguments.of("2001:200::", true),
                // 2001:db8::/32
                Arguments.of("2001:db7:ffff:ffff:ffff:ffff:ffff:ffff", true),
                Arguments.of("2001:db8::", false),
                Arguments.of("2001:db8:ffff:ffff:ffff:ffff:ffff:ffff", false),
                Arguments.of("2001:db9::", true),
                // 2002::/16
                Arguments.of("2001:ffff:ffff:ffff:ffff:ffff:ffff:ffff", true),
                Arguments.of("2002::", false),
                Arguments.of("2002:ffff:ffff:ffff:ffff:ffff:ffff:ffff", false),
                Arguments.of("2003::", true),
                // 3fff::/20 (RFC 9637 documentation)
                Arguments.of("3ffe:ffff:ffff:ffff:ffff:ffff:ffff:ffff", true),
                Arguments.of("3fff::", false),
                Arguments.of("3fff:fff:ffff:ffff:ffff:ffff:ffff:ffff", false),
                Arguments.of("3fff:1000::", true),
                // IPv4-mapped IPv6
                Arguments.of("::ffff:127.0.0.1", false),
                Arguments.of("::ffff:10.0.0.1", false),
                Arguments.of("::ffff:169.254.169.254", false),
                Arguments.of("::ffff:8.8.8.8", true));
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13, 21, 34})
    void neverAllowsRandomNonPublicIpv4OrIpv6Addresses(long seed) throws UnknownHostException {
        var random = new SplittableRandom(seed);

        for (int i = 0; i < 64; i++) {
            byte[] private10 = {10, (byte) random.nextInt(256), (byte) random.nextInt(256), (byte) random.nextInt(256)};
            assertThat(AddressFilter.isPublic(InetAddress.getByAddress(private10)))
                    .isFalse();

            byte[] loopback = {127, (byte) random.nextInt(256), (byte) random.nextInt(256), (byte) random.nextInt(256)};
            assertThat(AddressFilter.isPublic(InetAddress.getByAddress(loopback)))
                    .isFalse();

            byte[] linkLocal = {(byte) 169, (byte) 254, (byte) random.nextInt(256), (byte) random.nextInt(256)};
            assertThat(AddressFilter.isPublic(InetAddress.getByAddress(linkLocal)))
                    .isFalse();

            byte[] ulaV6 = new byte[16];
            random.nextBytes(ulaV6);
            ulaV6[0] = (byte) (0xFC | random.nextInt(2));
            assertThat(AddressFilter.isPublic(InetAddress.getByAddress(ulaV6))).isFalse();

            byte[] mappedPrivate = new byte[16];
            mappedPrivate[10] = (byte) 0xFF;
            mappedPrivate[11] = (byte) 0xFF;
            mappedPrivate[12] = (byte) 192;
            mappedPrivate[13] = (byte) 168;
            mappedPrivate[14] = (byte) random.nextInt(256);
            mappedPrivate[15] = (byte) random.nextInt(256);
            assertThat(AddressFilter.isPublic(InetAddress.getByAddress(mappedPrivate)))
                    .isFalse();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "file:///etc/passwd",
                "ftp://example.com/a.png",
                "gopher://example.com/1",
                "https://user:secret@example.com/a.png"
            })
    void refusesDisallowedSchemesAndUserInfo(String rawUrl) {
        var filter = new AddressFilter(host -> List.of(publicAddress()), AddressFilter::isPublic);

        assertThatThrownBy(() -> filter.check(URI.create(rawUrl), UrlSettings.defaults()))
                .isInstanceOf(SourceRefusedException.class);
    }

    @Test
    void refusesAHostWithOnePrivateAddressAmongSeveral() throws UnknownHostException {
        InetAddress pub = InetAddress.getByName("93.184.216.34");
        InetAddress priv = InetAddress.getByName("10.0.0.5");
        var filter = new AddressFilter(host -> List.of(pub, priv), AddressFilter::isPublic);

        assertThatThrownBy(() -> filter.check(URI.create("https://dual.example.com/a.png"), UrlSettings.defaults()))
                .isInstanceOf(SourceRefusedException.class);
    }

    @Test
    void refusesAHostWithNoAddresses() {
        var filter = new AddressFilter(host -> List.of(), AddressFilter::isPublic);

        assertThatThrownBy(() -> filter.check(URI.create("https://empty.example.com/a.png"), UrlSettings.defaults()))
                .isInstanceOf(SourceRefusedException.class);
    }

    @Test
    void refusesAHostThatOnlyEndsWithAnAllowedHost() {
        var settings = withHostLists(Set.of("example.com"), Set.of());
        var filter = new AddressFilter(host -> List.of(publicAddress()), AddressFilter::isPublic);

        assertThatThrownBy(() -> filter.check(URI.create("https://evil-example.com/a.png"), settings))
                .isInstanceOf(SourceRefusedException.class);
        assertThatThrownBy(() -> filter.check(URI.create("https://example.com.evil.net/a.png"), settings))
                .isInstanceOf(SourceRefusedException.class);
        assertThatCode(() -> filter.check(URI.create("https://EXAMPLE.COM./a.png"), settings))
                .doesNotThrowAnyException();
    }

    @Test
    void refusesAnAllowedHostThatResolvesToAPrivateAddress() throws UnknownHostException {
        InetAddress metadata = InetAddress.getByName("169.254.169.254");
        var settings = withHostLists(Set.of("example.com"), Set.of());
        var filter = new AddressFilter(host -> List.of(metadata), AddressFilter::isPublic);

        assertThatThrownBy(() -> filter.check(URI.create("https://example.com/a.png"), settings))
                .isInstanceOf(SourceRefusedException.class);
    }

    @Test
    void allowsInternalHostListedInAllowedInternalHostsEvenWhenAllowedHostsIsNonEmpty() {
        InetAddress internal = InetAddress.getLoopbackAddress();
        var settings = withHostLists(Set.of("cdn.example.com"), Set.of("assets.internal"));
        var filter = new AddressFilter(host -> List.of(internal), AddressFilter::isPublic);

        assertThatCode(() -> filter.check(URI.create("http://assets.internal:8080/logo.png"), settings))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> filter.check(URI.create("http://user:pass@assets.internal/logo.png"), settings))
                .isInstanceOf(SourceRefusedException.class);
    }

    @Test
    void validatesUrlSettingsBoundsAndHostEntries() {
        assertThatThrownBy(() -> new UrlSettings(
                        0L,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(10),
                        3,
                        8,
                        2,
                        Duration.ofSeconds(5),
                        Set.of(),
                        Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new UrlSettings(
                        UrlSettings.MAX_DOWNLOAD_CEILING + 1,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(10),
                        3,
                        8,
                        2,
                        Duration.ofSeconds(5),
                        Set.of(),
                        Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> withHostLists(Set.of("*.example.com"), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> withHostLists(Set.of("example.com:8080"), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static UrlSettings withHostLists(Set<String> allowed, Set<String> internal) {
        return new UrlSettings(
                UrlSettings.DEFAULT_MAX_DOWNLOAD_BYTES,
                UrlSettings.DEFAULT_CONNECT_TIMEOUT,
                UrlSettings.DEFAULT_TIMEOUT,
                UrlSettings.DEFAULT_MAX_REDIRECTS,
                UrlSettings.DEFAULT_MAX_CONCURRENT,
                UrlSettings.DEFAULT_MAX_CONCURRENT_PER_HOST,
                UrlSettings.DEFAULT_MIN_REFRESH,
                allowed,
                internal);
    }

    private static InetAddress publicAddress() {
        try {
            return InetAddress.getByName("93.184.216.34");
        } catch (UnknownHostException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
