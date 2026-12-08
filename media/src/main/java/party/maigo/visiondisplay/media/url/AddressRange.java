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
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/** Immutable CIDR prefix matching raw IPv4 (4-byte) or IPv6 (16-byte) address arrays (S2). */
final class AddressRange {
    private final byte[] network;
    private final int fullBytes;
    private final int remainingMask;

    private AddressRange(byte[] network, int prefixLength) {
        this.network = network;
        this.fullBytes = prefixLength / 8;
        int remBits = prefixLength % 8;
        this.remainingMask = remBits == 0 ? 0 : (0xFF << (8 - remBits)) & 0xFF;
    }

    static AddressRange of(String cidr) {
        int slash = cidr.indexOf('/');
        if (slash <= 0 || slash == cidr.length() - 1) {
            throw new IllegalArgumentException("invalid CIDR: " + cidr);
        }

        String addressText = cidr.substring(0, slash);
        int prefixLength = Integer.parseInt(cidr.substring(slash + 1));

        byte[] bytes;
        try {
            bytes = InetAddress.getByName(addressText).getAddress();
        } catch (UnknownHostException invalid) {
            throw new IllegalArgumentException("invalid CIDR address: " + cidr, invalid);
        }

        int maxBits = bytes.length * 8;
        if (prefixLength < 0 || prefixLength > maxBits) {
            throw new IllegalArgumentException("invalid CIDR prefix length: " + cidr);
        }

        return new AddressRange(bytes, prefixLength);
    }

    static List<AddressRange> all(String... cidrs) {
        List<AddressRange> ranges = new ArrayList<>(cidrs.length);

        for (String cidr : cidrs) {
            ranges.add(of(cidr));
        }

        return List.copyOf(ranges);
    }

    boolean contains(byte[] candidate) {
        if (candidate.length != network.length) {
            return false;
        }

        for (int i = 0; i < fullBytes; i++) {
            if (candidate[i] != network[i]) {
                return false;
            }
        }

        if (remainingMask != 0) {
            int candidateByte = Byte.toUnsignedInt(candidate[fullBytes]);
            int networkByte = Byte.toUnsignedInt(network[fullBytes]);

            return (candidateByte & remainingMask) == (networkByte & remainingMask);
        }

        return true;
    }
}
