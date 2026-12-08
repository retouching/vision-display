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

package party.maigo.visiondisplay.backend.bukkit.transport;

import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.manager.protocol.ProtocolManager;
import com.github.retrooper.packetevents.netty.channel.ChannelHelper;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBundle;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import io.netty.channel.Channel;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.backend.bukkit.itemframe.ItemFramePackets;
import party.maigo.visiondisplay.backend.bukkit.version.ItemFrameMetadata;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.transport.MapPatch;
import party.maigo.visiondisplay.core.transport.PreparedPatches;
import party.maigo.visiondisplay.core.transport.Transport;

/**
 * PacketEvents implementation of {@link Transport} with bundle splitting at {@link #MAX_BUNDLE_PACKETS} (P12) and
 * Netty {@link Channel#isWritable()} backpressure checks (P5).
 *
 * <p>Thread-safe: all PacketEvents lookups are concurrent and writes execute on the viewer's Netty event loop.
 */
public final class PacketEventsTransport implements Transport {
    /** Maximum number of inner packets placed inside a single Minecraft bundle delimiter pair (P12). */
    public static final int MAX_BUNDLE_PACKETS = 2048;

    private final Function<UUID, @Nullable Object> channelLookup;
    private final Function<Object, @Nullable User> userLookup;
    private final BiFunction<PacketWrapper<?>, Object, Object[]> encoder;
    private final BiConsumer<Object, Object> silentWriter;
    private final BiConsumer<Object, Runnable> eventLoopRunner;
    private final Consumer<Object> flusher;
    private final ItemFrameMetadata itemFrameMetadata;

    /**
     * Creates a production transport backed by the shared {@link PacketEventsAPI} instance.
     *
     * @param packetEvents the shared PacketEvents API
     * @param itemFrameMetadata the versioned metadata indices for virtual item frames
     */
    public PacketEventsTransport(PacketEventsAPI<?> packetEvents, ItemFrameMetadata itemFrameMetadata) {
        Objects.requireNonNull(packetEvents, "packetEvents");
        Objects.requireNonNull(itemFrameMetadata, "itemFrameMetadata");

        ProtocolManager protocol = packetEvents.getProtocolManager();
        this.channelLookup = protocol::getChannel;
        this.userLookup = protocol::getUser;
        this.encoder = (wrapper, channel) -> protocol.transformWrappers(wrapper, channel, true);
        this.silentWriter = protocol::writePacketSilently;
        this.eventLoopRunner = ChannelHelper::runInEventLoop;
        this.flusher = ChannelHelper::flush;
        this.itemFrameMetadata = itemFrameMetadata;
    }

    PacketEventsTransport(
            Function<UUID, @Nullable Object> channelLookup,
            Function<Object, @Nullable User> userLookup,
            BiFunction<PacketWrapper<?>, Object, Object[]> encoder,
            BiConsumer<Object, Object> silentWriter,
            BiConsumer<Object, Runnable> eventLoopRunner,
            Consumer<Object> flusher,
            ItemFrameMetadata itemFrameMetadata) {
        this.channelLookup = Objects.requireNonNull(channelLookup, "channelLookup");
        this.userLookup = Objects.requireNonNull(userLookup, "userLookup");
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.silentWriter = Objects.requireNonNull(silentWriter, "silentWriter");
        this.eventLoopRunner = Objects.requireNonNull(eventLoopRunner, "eventLoopRunner");
        this.flusher = Objects.requireNonNull(flusher, "flusher");
        this.itemFrameMetadata = Objects.requireNonNull(itemFrameMetadata, "itemFrameMetadata");
    }

    @Override
    public void spawnItemFrames(UUID viewer, ScreenLayout layout) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(layout, "layout");

        Object channel = playChannel(viewer);
        if (channel == null) {
            return;
        }

        List<PacketWrapper<?>> packets = ItemFramePackets.spawnPackets(layout, itemFrameMetadata);
        if (packets.isEmpty()) {
            return;
        }

        Object[] buffers = encodeBundled(packets, new WrapperPlayServerBundle(), channel);
        eventLoopRunner.accept(channel, () -> writeAndFlush(channel, buffers));
    }

    @Override
    public void destroyItemFrames(UUID viewer, ScreenLayout layout) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(layout, "layout");

        Object channel = playChannel(viewer);
        if (channel == null) {
            return;
        }

        WrapperPlayServerDestroyEntities destroy = ItemFramePackets.destroyPacket(layout);
        Object[] encoded = encodeSingle(destroy, channel);
        eventLoopRunner.accept(channel, () -> writeAndFlush(channel, encoded));
    }

    @Override
    public boolean isWritable(UUID viewer) {
        Objects.requireNonNull(viewer, "viewer");

        Object channel = playChannel(viewer);
        if (channel == null) {
            return false;
        }

        return channel instanceof Channel nettyChannel && nettyChannel.isWritable();
    }

    @Override
    public PreparedPatches prepare(List<MapPatch> patches) {
        Objects.requireNonNull(patches, "patches");

        return MapPackets.from(patches);
    }

    @Override
    public int send(UUID viewer, PreparedPatches prepared, int from, int count) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(prepared, "prepared");

        if (!(prepared instanceof MapPackets packets)) {
            throw new IllegalArgumentException(
                    "Unexpected PreparedPatches type: " + prepared.getClass().getName());
        }

        Objects.checkFromIndexSize(from, count, packets.count());
        if (count == 0) {
            return 0;
        }

        Object channel = playChannel(viewer);
        if (channel == null) {
            return 0;
        }

        Object[] buffers = encodeSlice(packets, channel, from, count);
        eventLoopRunner.accept(channel, () -> writeAndFlush(channel, buffers));

        return packets.byteCount(from, count);
    }

    private @Nullable Object playChannel(UUID viewer) {
        Object channel = channelLookup.apply(viewer);
        if (channel == null) {
            return null;
        }

        User user = userLookup.apply(channel);
        if (user == null || user.getEncoderState() != ConnectionState.PLAY) {
            return null;
        }

        return channel;
    }

    private Object[] encodeSlice(MapPackets packets, Object channel, int from, int count) {
        int bundles = (count + MAX_BUNDLE_PACKETS - 1) / MAX_BUNDLE_PACKETS;
        Object[] buffers = new Object[count + 2 * bundles];
        int next = 0;

        for (int start = 0; start < count; start += MAX_BUNDLE_PACKETS) {
            int end = Math.min(count, start + MAX_BUNDLE_PACKETS);

            buffers[next++] = encodeOne(packets.delimiter(), channel);
            for (int index = start; index < end; index++) {
                buffers[next++] = encodeOne(packets.wrapper(from + index), channel);
            }
            buffers[next++] = encodeOne(packets.delimiter(), channel);
        }

        return buffers;
    }

    private Object[] encodeBundled(List<PacketWrapper<?>> packets, WrapperPlayServerBundle delimiter, Object channel) {
        int count = packets.size();
        int bundles = (count + MAX_BUNDLE_PACKETS - 1) / MAX_BUNDLE_PACKETS;
        Object[] buffers = new Object[count + 2 * bundles];
        int next = 0;

        for (int start = 0; start < count; start += MAX_BUNDLE_PACKETS) {
            int end = Math.min(count, start + MAX_BUNDLE_PACKETS);

            buffers[next++] = encodeOne(delimiter, channel);
            for (int index = start; index < end; index++) {
                buffers[next++] = encodeOne(packets.get(index), channel);
            }
            buffers[next++] = encodeOne(delimiter, channel);
        }

        return buffers;
    }

    private Object[] encodeSingle(PacketWrapper<?> wrapper, Object channel) {
        return encoder.apply(wrapper, channel);
    }

    private Object encodeOne(PacketWrapper<?> wrapper, Object channel) {
        return encoder.apply(wrapper, channel)[0];
    }

    private void writeAndFlush(Object channel, Object[] buffers) {
        for (Object buffer : buffers) {
            silentWriter.accept(channel, buffer);
        }

        flusher.accept(channel);
    }
}
