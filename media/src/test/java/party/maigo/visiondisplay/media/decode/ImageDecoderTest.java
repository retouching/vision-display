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

package party.maigo.visiondisplay.media.decode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

final class ImageDecoderTest {
    // Minimal valid 1x1 lossless WebP (VP8L) red pixel (0xFFFF0000).
    private static final byte[] MINIMAL_WEBP =
            Base64.getDecoder().decode("UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=");

    @Test
    void detectsMagicBytesForSupportedFormats() throws IOException {
        byte[] png = encodeImage(4, 4, "png");
        byte[] jpeg = encodeImage(4, 4, "jpeg");
        byte[] gif = encodeImage(4, 4, "gif");

        assertThat(ImageFormat.detect(png)).isEqualTo(ImageFormat.PNG);
        assertThat(ImageFormat.detect(jpeg)).isEqualTo(ImageFormat.JPEG);
        assertThat(ImageFormat.detect(gif)).isEqualTo(ImageFormat.GIF);
        assertThat(ImageFormat.detect(MINIMAL_WEBP)).isEqualTo(ImageFormat.WEBP);
    }

    @Test
    void refusesUnknownOrUnsupportedMagicBytes() {
        var decoder = new ImageDecoder(1_000_000);
        byte[] bmp = new byte[] {'B', 'M', 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8);
        byte[] riffNotWebp = "RIFF\0\0\0\0WAVE".getBytes(StandardCharsets.US_ASCII);

        assertThatThrownBy(() -> decoder.decode(new byte[0])).isInstanceOf(SourceRefusedException.class);
        assertThatThrownBy(() -> decoder.decode(bmp)).isInstanceOf(SourceRefusedException.class);
        assertThatThrownBy(() -> decoder.decode(svg)).isInstanceOf(SourceRefusedException.class);
        assertThatThrownBy(() -> decoder.decode(riffNotWebp)).isInstanceOf(SourceRefusedException.class);
    }

    @Test
    void decodesValidPngJpegGifAndWebp() throws IOException {
        var decoder = new ImageDecoder(1_000_000);

        DecodedImage png = decoder.decode(encodeImage(8, 6, "png"));
        DecodedImage jpeg = decoder.decode(encodeImage(8, 6, "jpeg"));
        DecodedImage gif = decoder.decode(encodeImage(8, 6, "gif"));
        DecodedImage webp = decoder.decode(MINIMAL_WEBP);

        assertThat(png.width()).isEqualTo(8);
        assertThat(png.height()).isEqualTo(6);
        assertThat(png.argb()).hasSize(48);
        assertThat(jpeg.width()).isEqualTo(8);
        assertThat(jpeg.height()).isEqualTo(6);
        assertThat(gif.width()).isEqualTo(8);
        assertThat(gif.height()).isEqualTo(6);
        assertThat(webp.width()).isEqualTo(1);
        assertThat(webp.height()).isEqualTo(1);
    }

    @Test
    void refusesImageOverMaxImagePixelsBeforeDecoding() {
        var decoder = new ImageDecoder(1_000_000);
        byte[] hugeHeaderOnlyPng = pngHeaderOnly(10_000, 10_000);

        assertThatThrownBy(() -> decoder.decode(hugeHeaderOnlyPng))
                .isInstanceOf(SourceRefusedException.class)
                .hasMessageContaining("10000x10000");
    }

    @ParameterizedTest
    @ValueSource(strings = {"png", "jpeg", "gif"})
    void wrapsTruncatedOrCorruptImageInSourceLoadException(String format) throws IOException {
        var decoder = new ImageDecoder(1_000_000);
        byte[] valid = encodeImage(16, 16, format);
        byte[] truncated = new byte[Math.min(12, valid.length - 1)];
        System.arraycopy(valid, 0, truncated, 0, truncated.length);

        assertThatThrownBy(() -> decoder.decode(truncated)).isInstanceOf(SourceLoadException.class);
    }

    @Test
    void wrapsCorruptWebpInSourceLoadException() {
        var decoder = new ImageDecoder(1_000_000);
        byte[] corruptWebp = "RIFF\u0010\0\0\0WEBPVP8 \0\0\0\0".getBytes(StandardCharsets.ISO_8859_1);

        assertThatThrownBy(() -> decoder.decode(corruptWebp)).isInstanceOf(SourceLoadException.class);
    }

    @Test
    void subsamplesLargeImageWhenTargetIsLessThanHalf() throws IOException {
        var decoder = new ImageDecoder(1_000_000);
        byte[] png = encodeImage(128, 128, "png");

        DecodedImage decoded = decoder.decode(png, 32, 32);

        assertThat(decoded.width()).isLessThanOrEqualTo(64);
        assertThat(decoded.height()).isLessThanOrEqualTo(64);
    }

    @Test
    void acquiresAndReleasesDecodePermitsOnSuccessAndFailure() throws IOException {
        var permits = new Semaphore(64);
        var decoder = new ImageDecoder(1_000_000, permits);
        byte[] validPng = encodeImage(8, 6, "png");
        byte[] headerOnlyCorruptPng = pngHeaderOnly(4, 4);

        DecodedImage decoded = decoder.decode(validPng);

        assertThat(decoded.width()).isEqualTo(8);
        assertThat(permits.availablePermits()).isEqualTo(64);

        assertThatThrownBy(() -> decoder.decode(headerOnlyCorruptPng)).isInstanceOf(SourceLoadException.class);
        assertThat(permits.availablePermits()).isEqualTo(64);
    }

    @Test
    void failsWithSourceLoadExceptionWhenDecodePermitsTimeOut() throws IOException {
        var permits = new Semaphore(0);
        var decoder = new ImageDecoder(1_000_000, permits, Duration.ofMillis(20));
        byte[] png = encodeImage(4, 4, "png");

        assertThatThrownBy(() -> decoder.decode(png))
                .isInstanceOf(SourceLoadException.class)
                .hasMessageContaining("budget busy");
        assertThat(permits.availablePermits()).isZero();
    }

    @Test
    void failsWithSourceLoadExceptionAndRestoresInterruptFlagWhenPermitWaitIsInterrupted() throws IOException {
        var permits = new Semaphore(0);
        var decoder = new ImageDecoder(1_000_000, permits, Duration.ofSeconds(5));
        byte[] png = encodeImage(4, 4, "png");

        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> decoder.decode(png))
                    .isInstanceOf(SourceLoadException.class)
                    .hasMessageContaining("interrupted");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertThat(permits.availablePermits()).isZero();
        } finally {
            Thread.interrupted();
        }
    }

    private static byte[] encodeImage(int width, int height, String format) throws IOException {
        int imageType = "jpeg".equals(format) ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB;
        var image = new BufferedImage(width, height, imageType);

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, 0xFF336699);
            }
        }

        var out = new ByteArrayOutputStream();
        boolean written = ImageIO.write(image, format, out);
        assertThat(written).isTrue();

        return out.toByteArray();
    }

    private static byte[] pngHeaderOnly(int width, int height) {
        var buffer = ByteBuffer.allocate(8 + 4 + 4 + 13 + 4);
        buffer.put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        buffer.putInt(13);

        int crcStart = buffer.position();
        buffer.put(new byte[] {'I', 'H', 'D', 'R'});
        buffer.putInt(width);
        buffer.putInt(height);
        buffer.put((byte) 8);
        buffer.put((byte) 6);
        buffer.put((byte) 0);
        buffer.put((byte) 0);
        buffer.put((byte) 0);

        var crc = new CRC32();
        crc.update(buffer.array(), crcStart, 17);
        buffer.putInt((int) crc.getValue());

        return buffer.array();
    }
}
