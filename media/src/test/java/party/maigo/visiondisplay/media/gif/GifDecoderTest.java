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

package party.maigo.visiondisplay.media.gif;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Iterator;
import java.util.concurrent.Semaphore;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.engine.MemoryBudget;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.media.MediaSettings;

final class GifDecoderTest {
    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();
    private static final RenderOptions OPTIONS = RenderOptions.builder()
            .fitMode(FitMode.STRETCH)
            .ditherMode(DitherMode.NONE)
            .build();

    @Test
    void decodesAnimatedGifAsTileDeltasAndReplaysWithTimingAndLooping() throws IOException {
        byte[] gif =
                createAnimatedGif(128, 128, new Color[] {Color.RED, Color.BLUE, Color.GREEN}, new int[] {10, 20, 10});
        var budget = new MemoryBudget(MediaSettings.DEFAULT_MAX_CACHE_BYTES);
        var decoder = new GifDecoder(
                MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                MediaSettings.DEFAULT_MAX_GIF_FRAMES,
                MediaSettings.DEFAULT_MAX_ANIMATION_MEMORY_BYTES,
                budget);

        DecodedGif decoded = decoder.decode(gif, OPTIONS, 1, 1, PALETTE);

        assertThat(decoded.frameCount()).isEqualTo(3);
        assertThat(decoded.durationNanos()).isEqualTo(400_000_000L);
        assertThat(decoded.storedBytes()).isGreaterThan(0L);
        assertThat(budget.usedBytes()).isEqualTo(decoded.storedBytes());

        try (var provider = new GifFrameProvider(decoded)) {
            byte[] canvas = new byte[Canvas.MAP_BYTES];
            long[] dirty = new long[1];

            assertThat(provider.advance(0L, canvas, dirty)).isTrue();
            byte redIndex = canvas[0];
            assertThat(dirty[0]).isEqualTo(-1L);

            Arrays.fill(dirty, 0L);
            assertThat(provider.advance(100_000_000L, canvas, dirty)).isTrue();
            byte blueIndex = canvas[0];
            assertThat(blueIndex).isNotEqualTo(redIndex);

            Arrays.fill(dirty, 0L);
            assertThat(provider.advance(300_000_000L, canvas, dirty)).isTrue();
            byte greenIndex = canvas[0];
            assertThat(greenIndex).isNotEqualTo(blueIndex);

            // Looping wraps back to frame 0 at 400ms.
            Arrays.fill(dirty, 0L);
            assertThat(provider.advance(400_000_000L, canvas, dirty)).isTrue();
            assertThat(canvas[0]).isEqualTo(redIndex);
            assertThat(provider.isEnded()).isFalse();

            // Non-looping ends at 400ms.
            provider.setLooping(false);
            provider.seek(0L);
            assertThat(provider.advance(400_000_000L, canvas, dirty)).isTrue();
            assertThat(provider.isEnded()).isTrue();
        }

        assertThat(budget.usedBytes()).isEqualTo(0L);
    }

    @Test
    void storesOnlyChangedTilesInDeltaFrames() throws IOException {
        BufferedImage frame0 = solidImage(128, 128, Color.WHITE);
        BufferedImage frame1 = solidImage(128, 128, Color.WHITE);
        Graphics2D g = frame1.createGraphics();
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, 16, 16); // only tile 0 changes
        g.dispose();

        byte[] gif = encodeGifFrames(new BufferedImage[] {frame0, frame1}, new int[] {10, 10});
        var budget = new MemoryBudget(MediaSettings.DEFAULT_MAX_CACHE_BYTES);
        var decoder = new GifDecoder(
                MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                MediaSettings.DEFAULT_MAX_GIF_FRAMES,
                MediaSettings.DEFAULT_MAX_ANIMATION_MEMORY_BYTES,
                budget);

        DecodedGif decoded = decoder.decode(gif, OPTIONS, 1, 1, PALETTE);

        // Frame 0 has all 64 tiles (16384 B); frame 1 and wrap-around delta each have only 1 tile (256 B).
        assertThat(decoded.storedBytes()).isLessThan(Canvas.MAP_BYTES + 2 * Canvas.TILE_BYTES + 128);
        decoded.release();
        assertThat(budget.usedBytes()).isEqualTo(0L);
    }

    @Test
    void refusesGifExceedingMaxGifFrames() throws IOException {
        byte[] gif = createAnimatedGif(
                32, 32, new Color[] {Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW}, new int[] {10, 10, 10, 10});
        var budget = new MemoryBudget(MediaSettings.DEFAULT_MAX_CACHE_BYTES);
        var decoder = new GifDecoder(
                MediaSettings.DEFAULT_MAX_IMAGE_PIXELS, 3, MediaSettings.DEFAULT_MAX_ANIMATION_MEMORY_BYTES, budget);

        assertThatThrownBy(() -> decoder.decode(gif, OPTIONS, 1, 1, PALETTE))
                .isInstanceOf(SourceRefusedException.class);
        assertThat(budget.usedBytes()).isEqualTo(0L);
    }

    @Test
    void refusesAGifWhoseDecodedSizeExceedsTheAnimationBudget() throws IOException {
        byte[] gif =
                createAnimatedGif(128, 128, new Color[] {Color.RED, Color.BLUE, Color.GREEN}, new int[] {10, 10, 10});
        var budget = new MemoryBudget(MediaSettings.DEFAULT_MAX_CACHE_BYTES);
        // Budget of 20,000 bytes fits frame 0 (16,384 B) but refuses frame 1 (another 16,384 B).
        var decoder = new GifDecoder(MediaSettings.DEFAULT_MAX_IMAGE_PIXELS, 600, 20_000L, budget);

        assertThatThrownBy(() -> decoder.decode(gif, OPTIONS, 1, 1, PALETTE))
                .isInstanceOf(SourceRefusedException.class);
        assertThat(budget.usedBytes()).isEqualTo(0L);
    }

    @Test
    void refusesGifWhenSharedTotalMemoryBudgetIsExhausted() throws IOException {
        byte[] gif = createAnimatedGif(128, 128, new Color[] {Color.RED, Color.BLUE}, new int[] {10, 10});
        var sharedBudget = new MemoryBudget(20_000L);
        var decoder = new GifDecoder(
                MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                600,
                MediaSettings.DEFAULT_MAX_ANIMATION_MEMORY_BYTES,
                sharedBudget);

        assertThatThrownBy(() -> decoder.decode(gif, OPTIONS, 1, 1, PALETTE))
                .isInstanceOf(SourceRefusedException.class);
        assertThat(sharedBudget.usedBytes()).isEqualTo(0L);
    }

    @Test
    void acquiresAndReleasesDecodePermitsAndTimesOutWhenBusy() throws IOException {
        byte[] gif = createAnimatedGif(64, 64, new Color[] {Color.RED, Color.BLUE}, new int[] {10, 10});
        var sharedBudget = new MemoryBudget(MediaSettings.DEFAULT_MAX_CACHE_BYTES);
        var permits = new Semaphore(64 * 64);
        var decoder = new GifDecoder(
                MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                600,
                MediaSettings.DEFAULT_MAX_ANIMATION_MEMORY_BYTES,
                sharedBudget,
                permits,
                Duration.ofMillis(50));

        DecodedGif decoded = decoder.decode(gif, OPTIONS, 1, 1, PALETTE);
        assertThat(permits.availablePermits()).isEqualTo(64 * 64);
        decoded.release();

        // Exhaust permits and verify GifDecoder times out with SourceLoadException instead of allocating.
        permits.acquireUninterruptibly(64 * 64);
        try {
            assertThatThrownBy(() -> decoder.decode(gif, OPTIONS, 1, 1, PALETTE))
                    .isInstanceOf(SourceLoadException.class);
        } finally {
            permits.release(64 * 64);
        }
        assertThat(permits.availablePermits()).isEqualTo(64 * 64);
    }

    private static byte[] createAnimatedGif(int width, int height, Color[] colors, int[] delaysCs) throws IOException {
        BufferedImage[] frames = new BufferedImage[colors.length];
        for (int i = 0; i < colors.length; i++) {
            frames[i] = solidImage(width, height, colors[i]);
        }

        return encodeGifFrames(frames, delaysCs);
    }

    private static BufferedImage solidImage(int width, int height, Color color) {
        var img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.dispose();
        return img;
    }

    private static byte[] encodeGifFrames(BufferedImage[] frames, int[] delaysCs) throws IOException {
        var out = new ByteArrayOutputStream();
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("gif");
        ImageWriter writer = writers.next();

        try (var ios = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(ios);
            writer.prepareWriteSequence(null);

            for (int i = 0; i < frames.length; i++) {
                ImageWriteParam param = writer.getDefaultWriteParam();
                IIOMetadata meta =
                        writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(frames[i]), param);
                String formatName = meta.getNativeMetadataFormatName();
                IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree(formatName);
                IIOMetadataNode gce = findOrCreateNode(root, "GraphicControlExtension");
                gce.setAttribute("disposalMethod", "none");
                gce.setAttribute("userInputFlag", "FALSE");
                gce.setAttribute("transparentColorFlag", "FALSE");
                gce.setAttribute("delayTime", Integer.toString(delaysCs[i]));
                gce.setAttribute("transparentColorIndex", "0");
                meta.setFromTree(formatName, root);

                writer.writeToSequence(new IIOImage(frames[i], null, meta), param);
            }

            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }

        return out.toByteArray();
    }

    private static IIOMetadataNode findOrCreateNode(IIOMetadataNode root, String name) {
        for (int i = 0; i < root.getLength(); i++) {
            if (root.item(i).getNodeName().equalsIgnoreCase(name)) {
                return (IIOMetadataNode) root.item(i);
            }
        }

        var node = new IIOMetadataNode(name);
        root.appendChild(node);
        return node;
    }
}
