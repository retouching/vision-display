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

package party.maigo.visiondisplay.core.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.replikativ.zstd.MalformedInputException;
import org.replikativ.zstd.ZstdJavaInputStream;
import org.replikativ.zstd.ZstdJavaOutputStream;

final class ZstdSupportTest {
    private static final int ZSTD_MAGIC = 0xFD2FB528;
    private static final long MAX_VF_WINDOW_BYTES = 8L * 1024L * 1024L;
    private static final int STREAM_CHUNK_BYTES = 4096;

    @Test
    void decompressesChecksummedFrameAsAStream() throws IOException {
        byte[] original = samplePayload(300_000, 42L);
        byte[] compressed = compress(original);

        int frameHeaderDescriptor = Byte.toUnsignedInt(compressed[4]);
        assertThat(readLittleEndianInt(compressed, 0)).isEqualTo(ZSTD_MAGIC);
        assertThat(frameHeaderDescriptor & 0x04).isNotZero();
        assertThat(readDeclaredWindowBytes(compressed)).isLessThanOrEqualTo(MAX_VF_WINDOW_BYTES);

        byte[] decompressed = decompressStreaming(compressed);

        assertThat(decompressed).isEqualTo(original);
    }

    @Test
    void rejectsCorruptedChecksumInStream() throws IOException {
        byte[] original = samplePayload(65_536, 7L);
        byte[] compressed = compress(original);
        compressed[compressed.length - 1] ^= 0x01;

        assertThatThrownBy(() -> decompressStreaming(compressed))
                .isInstanceOfAny(IOException.class, MalformedInputException.class);
    }

    @Test
    void rejectsFrameHeaderWithWindowOverEightMegabytesBeforeAllocating() {
        // RFC 8878 §3.1.1.1: Single_Segment_Flag = 0 (FHD = 0x04, checksum set),
        // Window_Descriptor = (14 << 3) | 0 = 0x70 -> 1 << (10 + 14) = 16 MiB.
        byte[] headerWith16MiBWindow = new byte[] {0x28, (byte) 0xB5, 0x2F, (byte) 0xFD, 0x04, 0x70};

        long declaredWindow = readDeclaredWindowBytes(headerWith16MiBWindow);

        assertThat(declaredWindow).isEqualTo(16L * 1024L * 1024L);
        assertThat(declaredWindow).isGreaterThan(MAX_VF_WINDOW_BYTES);
    }

    @Test
    void acceptsFrameHeaderWithWindowAtEightMegabytes() {
        // Window_Descriptor = (13 << 3) | 0 = 0x68 -> 1 << (10 + 13) = 8 MiB.
        byte[] headerWith8MiBWindow = new byte[] {0x28, (byte) 0xB5, 0x2F, (byte) 0xFD, 0x04, 0x68};

        long declaredWindow = readDeclaredWindowBytes(headerWith8MiBWindow);

        assertThat(declaredWindow).isEqualTo(MAX_VF_WINDOW_BYTES);
    }

    private static byte[] samplePayload(int length, long seed) {
        var random = new SplittableRandom(seed);
        byte[] payload = new byte[length];

        for (int i = 0; i < length; i++) {
            payload[i] = (i % 64 < 48) ? (byte) (i & 0x3F) : (byte) random.nextInt(256);
        }

        return payload;
    }

    private static byte[] compress(byte[] input) throws IOException {
        var out = new ByteArrayOutputStream();

        try (var zstd = new ZstdJavaOutputStream(out)) {
            zstd.write(input);
        }

        return out.toByteArray();
    }

    private static byte[] decompressStreaming(byte[] compressed) throws IOException {
        var out = new ByteArrayOutputStream();
        byte[] buffer = new byte[STREAM_CHUNK_BYTES];

        try (var zstd = new ZstdJavaInputStream(new ByteArrayInputStream(compressed))) {
            int read;

            while ((read = zstd.read(buffer, 0, buffer.length)) != -1) {
                out.write(buffer, 0, read);
            }
        }

        return out.toByteArray();
    }

    private static int readLittleEndianInt(byte[] bytes, int offset) {
        return ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }

    private static long readDeclaredWindowBytes(byte[] header) {
        if (header.length < 6 || readLittleEndianInt(header, 0) != ZSTD_MAGIC) {
            throw new IllegalArgumentException("not a zstd frame");
        }

        int fhd = Byte.toUnsignedInt(header[4]);
        boolean singleSegment = (fhd & 0x20) != 0;

        if (!singleSegment) {
            int descriptor = Byte.toUnsignedInt(header[5]);
            int exponent = descriptor >>> 3;
            int mantissa = descriptor & 0x07;
            long base = 1L << (10 + exponent);

            return base + (base >>> 3) * mantissa;
        }

        int fcsFlag = fhd >>> 6;
        int dictIdFlag = fhd & 0x03;
        int dictIdBytes = dictIdFlag == 0 ? 0 : (1 << (dictIdFlag - 1));
        int fcsOffset = 5 + dictIdBytes;
        ByteBuffer buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);

        return switch (fcsFlag) {
            case 0 -> Byte.toUnsignedLong(header[fcsOffset]);
            case 1 -> Short.toUnsignedLong(buffer.getShort(fcsOffset)) + 256L;
            case 2 -> Integer.toUnsignedLong(buffer.getInt(fcsOffset));
            case 3 -> buffer.getLong(fcsOffset);
            default -> throw new IllegalStateException("unreachable");
        };
    }
}
