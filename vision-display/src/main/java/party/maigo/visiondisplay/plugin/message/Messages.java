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

package party.maigo.visiondisplay.plugin.message;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable snapshot of translated command message templates loaded from {@code messages.yml}.
 *
 * <p>Colour codes ({@code &}) are translated once when templates are loaded. Placeholder values are inserted afterwards
 * with section signs and control characters stripped, and are never colour-translated.
 */
public final class Messages {
    private static final String VALID_COLOR_CODES = "0123456789AaBbCcDdEeFfKkLlMmNnOoRr";
    private static final char SECTION_SIGN = '\u00A7';

    private final Map<String, String> templates;
    private final String prefix;

    Messages(Map<String, String> templates) {
        this.templates = Map.copyOf(templates);
        this.prefix = this.templates.getOrDefault("prefix", "");
    }

    /**
     * Translates {@code &} Minecraft colour codes into {@code §} codes on a template string.
     *
     * @param template the raw template
     * @return the translated template
     */
    static String translateColors(String template) {
        Objects.requireNonNull(template, "template");

        char[] chars = template.toCharArray();

        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == '&' && VALID_COLOR_CODES.indexOf(chars[i + 1]) >= 0) {
                chars[i] = SECTION_SIGN;
                chars[i + 1] = Character.toLowerCase(chars[i + 1]);
            }
        }

        return new String(chars);
    }

    /** Formats the missing-permission message. */
    public String noPermission(String permission) {
        return prefixed("no-permission", Map.of("permission", permission));
    }

    /** Formats the player-only message. */
    public String playerOnly() {
        return prefixed("player-only", Map.of());
    }

    /** Formats the usage message. */
    public String usage(String usage) {
        return prefixed("usage", Map.of("usage", usage));
    }

    /** Formats the unknown-subcommand message. */
    public String unknownSubcommand(String subcommand, String usage) {
        return prefixed("unknown-subcommand", Map.of("subcommand", subcommand, "usage", usage));
    }

    /** Formats the invalid screen identifier message. */
    public String invalidId() {
        return prefixed("invalid-id", Map.of());
    }

    /** Formats the invalid screen size message. */
    public String invalidSize(String maxSize) {
        return prefixed("invalid-size", Map.of("max_size", maxSize));
    }

    /** Formats the missing target block message. */
    public String noTargetBlock() {
        return prefixed("no-target-block", Map.of());
    }

    /** Formats the screen-created confirmation message. */
    public String screenCreated(String id, String size, String facing, int x, int y, int z, String world) {
        return prefixed(
                "screen-created",
                Map.of(
                        "id", id,
                        "size", size,
                        "facing", facing,
                        "x", Integer.toString(x),
                        "y", Integer.toString(y),
                        "z", Integer.toString(z),
                        "world", world));
    }

    /** Formats the duplicate screen message. */
    public String screenAlreadyExists(String id) {
        return prefixed("screen-already-exists", Map.of("id", id));
    }

    /** Formats the screen-limit-reached message. */
    public String screenLimitReached() {
        return prefixed("screen-limit-reached", Map.of());
    }

    /** Formats the screen-not-found message. */
    public String screenNotFound(String id) {
        return prefixed("screen-not-found", Map.of("id", id));
    }

    /** Formats the screen-removed confirmation message. */
    public String screenRemoved(String id) {
        return prefixed("screen-removed", Map.of("id", id));
    }

    /** Formats the empty screen list message. */
    public String screenListEmpty() {
        return prefixed("screen-list-empty", Map.of());
    }

    /** Formats the screen list header. */
    public String screenListHeader(int count) {
        return prefixed("screen-list-header", Map.of("count", Integer.toString(count)));
    }

    /** Formats one screen list entry without the prefix. */
    public String screenListEntry(String id, String size, String world, String source) {
        return raw(
                "screen-list-entry",
                Map.of(
                        "id", id,
                        "size", size,
                        "world", world,
                        "source", source));
    }

    /** Formats the screen-info header. */
    public String screenInfoHeader(String id) {
        return prefixed("screen-info-header", Map.of("id", id));
    }

    /** Formats the screen-info geometry line without the prefix. */
    public String screenInfoGeometry(String size, String facing, int x, int y, int z, String world) {
        return raw(
                "screen-info-geometry",
                Map.of(
                        "size",
                        size,
                        "facing",
                        facing,
                        "x",
                        Integer.toString(x),
                        "y",
                        Integer.toString(y),
                        "z",
                        Integer.toString(z),
                        "world",
                        world));
    }

    /** Formats the screen-info global source line without the prefix (redacted per S11). */
    public String screenInfoSource(String source) {
        return raw("screen-info-source", Map.of("source", source));
    }

    /** Formats the screen-info viewer counts line without the prefix. */
    public String screenInfoViewers(int active, int paused, int groups) {
        return raw(
                "screen-info-viewers",
                Map.of(
                        "active", Integer.toString(active),
                        "paused", Integer.toString(paused),
                        "groups", Integer.toString(groups)));
    }

    /** Formats the screen-info runtime statistics line without the prefix. */
    public String screenInfoStats(String fps, long framesSent, long framesDropped, long bytesSent) {
        return raw(
                "screen-info-stats",
                Map.of(
                        "fps", fps,
                        "frames_sent", Long.toString(framesSent),
                        "frames_dropped", Long.toString(framesDropped),
                        "bytes_sent", Long.toString(bytesSent)));
    }

    /** Formats the screen-info playback line without the prefix. */
    public String screenInfoPlayback(String state, String position, String duration, boolean looping) {
        return raw(
                "screen-info-playback",
                Map.of(
                        "state", state,
                        "position", position,
                        "duration", duration,
                        "looping", Boolean.toString(looping)));
    }

    /** Formats the image-source confirmation message. */
    public String sourceSetImage(String id, String file) {
        return prefixed("source-set-image", Map.of("id", id, "file", file));
    }

    /** Formats the URL-source confirmation message with the redacted URL (S11). */
    public String sourceSetUrl(String id, String redactedUrl) {
        return prefixed("source-set-url", Map.of("id", id, "url", redactedUrl));
    }

    /** Formats the video-source confirmation message. */
    public String sourceSetVideo(String id, String file) {
        return prefixed("source-set-video", Map.of("id", id, "file", file));
    }

    /** Formats the invalid render-option message. */
    public String sourceInvalidOption(String option) {
        return prefixed("source-invalid-option", Map.of("option", option));
    }

    /** Formats the refused image-file message. */
    public String sourceFileRefused(String reason) {
        return prefixed("source-file-refused", Map.of("reason", reason));
    }

    /** Formats the refused URL message. */
    public String sourceUrlRefused(String reason) {
        return prefixed("source-url-refused", Map.of("reason", reason));
    }

    /** Formats the unsupported source-type message. */
    public String sourceUnsupportedType(String type) {
        return prefixed("source-unsupported-type", Map.of("type", type));
    }

    /** Formats the unknown-player message. */
    public String playerNotFound(String player) {
        return prefixed("player-not-found", Map.of("player", player));
    }

    /** Formats the per-player image-source confirmation message. */
    public String playerSourceSetImage(String id, String player, String file) {
        return prefixed("player-source-set-image", Map.of("id", id, "player", player, "file", file));
    }

    /** Formats the per-player URL-source confirmation message with the redacted URL (S11). */
    public String playerSourceSetUrl(String id, String player, String redactedUrl) {
        return prefixed("player-source-set-url", Map.of("id", id, "player", player, "url", redactedUrl));
    }

    /** Formats the per-player video-source confirmation message. */
    public String playerSourceSetVideo(String id, String player, String file) {
        return prefixed("player-source-set-video", Map.of("id", id, "player", player, "file", file));
    }

    /** Formats the per-player source-cleared confirmation message. */
    public String playerSourceCleared(String id, String player) {
        return prefixed("player-source-cleared", Map.of("id", id, "player", player));
    }

    /** Formats the refresh-started message. */
    public String refreshStarted(String id) {
        return prefixed("refresh-started", Map.of("id", id));
    }

    /** Formats the refresh-success message. */
    public String refreshSuccess(String id) {
        return prefixed("refresh-success", Map.of("id", id));
    }

    /** Formats the refresh-failed message. */
    public String refreshFailed(String id, String reason) {
        return prefixed("refresh-failed", Map.of("id", id, "reason", reason));
    }

    /** Formats the playback-started message. */
    public String playbackPlayed(String id) {
        return prefixed("playback-played", Map.of("id", id));
    }

    /** Formats the playback-paused message. */
    public String playbackPaused(String id) {
        return prefixed("playback-paused", Map.of("id", id));
    }

    /** Formats the playback-seeked message. */
    public String playbackSeeked(String id, String position) {
        return prefixed("playback-seeked", Map.of("id", id, "position", position));
    }

    /** Formats the invalid seek-time message. */
    public String playbackInvalidTime(String time) {
        return prefixed("playback-invalid-time", Map.of("time", time));
    }

    /** Formats the profile-started message. */
    public String profileStarted(String id, String duration) {
        return prefixed("profile-started", Map.of("id", id, "duration", duration));
    }

    /** Formats the profile report header. */
    public String profileHeader(String id, String duration) {
        return prefixed("profile-header", Map.of("id", id, "duration", duration));
    }

    /** Formats the profile viewers line without the prefix. */
    public String profileViewers(int active, int paused, int groups) {
        return raw(
                "profile-viewers",
                Map.of(
                        "active", Integer.toString(active),
                        "paused", Integer.toString(paused),
                        "groups", Integer.toString(groups)));
    }

    /** Formats the profile throughput line without the prefix. */
    public String profileThroughput(
            String fps,
            long framesSent,
            long framesDropped,
            long underruns,
            String bandwidthTotal,
            String bandwidthPerViewer) {
        return raw(
                "profile-throughput",
                Map.of(
                        "fps",
                        fps,
                        "frames_sent",
                        Long.toString(framesSent),
                        "frames_dropped",
                        Long.toString(framesDropped),
                        "underruns",
                        Long.toString(underruns),
                        "bandwidth_total",
                        bandwidthTotal,
                        "bandwidth_per_viewer",
                        bandwidthPerViewer));
    }

    /** Formats the profile turn-latency line without the prefix. */
    public String profileTurns(String turnP50Ms, String turnP99Ms, int samples) {
        return raw(
                "profile-turns",
                Map.of(
                        "turn_p50", turnP50Ms,
                        "turn_p99", turnP99Ms,
                        "samples", Integer.toString(samples)));
    }

    /** Formats the profile CPU line without the prefix. */
    public String profileCpu(String broadcast, String video, String media, String netty) {
        return raw(
                "profile-cpu",
                Map.of(
                        "cpu_broadcast", broadcast,
                        "cpu_video", video,
                        "cpu_media", media,
                        "cpu_netty", netty));
    }

    /** Formats the profile heap line without the prefix. */
    public String profileHeap(String heapStartMiB, String heapEndMiB, String heapDeltaMiB) {
        return raw(
                "profile-heap",
                Map.of(
                        "heap_start", heapStartMiB,
                        "heap_end", heapEndMiB,
                        "heap_delta", heapDeltaMiB));
    }

    /** Formats the compact single-line profile summary without the prefix. */
    public String profileSummary(String summary) {
        return raw("profile-summary", Map.of("summary", summary));
    }

    /** Formats the reload-started message. */
    public String reloadStarted() {
        return prefixed("reload-started", Map.of());
    }

    /** Formats the reload-success message. */
    public String reloadSuccess() {
        return prefixed("reload-success", Map.of());
    }

    /** Formats the reload-failed header message. */
    public String reloadFailed() {
        return prefixed("reload-failed", Map.of());
    }

    /** Formats one reload error entry without the prefix. */
    public String reloadErrorEntry(String error) {
        return raw("reload-error-entry", Map.of("error", error));
    }

    /** Formats a generic command failure message. */
    public String commandError(String error) {
        return prefixed("command-error", Map.of("error", error));
    }

    private String prefixed(String key, Map<String, String> placeholders) {
        return prefix + raw(key, placeholders);
    }

    private String raw(String key, Map<String, String> placeholders) {
        String rendered = templates.getOrDefault(key, key);

        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            String token = "{" + entry.getKey() + "}";
            String sanitized = LogSanitizer.sanitizeForMessage(entry.getValue());
            rendered = rendered.replace(token, sanitized);
        }

        return rendered;
    }
}
