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

package party.maigo.visiondisplay.backend.bukkit.version;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.util.Objects;

/**
 * Comparable Minecraft release version key used in {@code floorEntry} version tables (L16).
 *
 * @param major major version number (for example {@code 1} or {@code 26})
 * @param minor minor version number (for example {@code 21} or {@code 3})
 * @param patch patch version number (defaults to {@code 0} when omitted)
 */
public record MinecraftVersion(int major, int minor, int patch) implements Comparable<MinecraftVersion> {
    /** Oldest supported Minecraft version ({@code 1.21.0}). */
    public static final MinecraftVersion V_1_21 = new MinecraftVersion(1, 21, 0);

    /** Minecraft {@code 1.21.6}, where {@code HangingEntity} inserted the direction metadata field at index 8. */
    public static final MinecraftVersion V_1_21_6 = new MinecraftVersion(1, 21, 6);

    /** Validates non-negative version components. */
    public MinecraftVersion {
        if (major < 0 || minor < 0 || patch < 0) {
            throw new IllegalArgumentException(
                    "version components must be non-negative: " + major + "." + minor + "." + patch);
        }
    }

    /**
     * Converts a PacketEvents {@link ServerVersion} into a {@link MinecraftVersion}.
     *
     * @param version the PacketEvents server version
     * @return the parsed Minecraft version
     * @throws IllegalStateException if PacketEvents reports an unknown or unsupported server version
     */
    public static MinecraftVersion fromServerVersion(ServerVersion version) {
        Objects.requireNonNull(version, "version");

        if (version == ServerVersion.ERROR) {
            throw new IllegalStateException("Unsupported server version: " + version);
        }

        String releaseName = version.getReleaseName();
        if (releaseName == null || releaseName.isBlank()) {
            throw new IllegalStateException("Unsupported server version: " + version);
        }

        String[] parts = releaseName.split("\\.", -1);
        if (parts.length < 2 || parts.length > 3) {
            throw new IllegalStateException("Unsupported server version: " + releaseName);
        }

        try {
            int major = Integer.parseInt(parts[0]);
            int minor = Integer.parseInt(parts[1]);
            int patch = parts.length == 3 ? Integer.parseInt(parts[2]) : 0;
            return new MinecraftVersion(major, minor, patch);
        } catch (IllegalArgumentException failure) {
            throw new IllegalStateException("Unsupported server version: " + releaseName, failure);
        }
    }

    @Override
    public int compareTo(MinecraftVersion other) {
        int cmp = Integer.compare(major, other.major);
        if (cmp != 0) {
            return cmp;
        }

        cmp = Integer.compare(minor, other.minor);
        if (cmp != 0) {
            return cmp;
        }

        return Integer.compare(patch, other.patch);
    }

    @Override
    public String toString() {
        return patch == 0 ? major + "." + minor : major + "." + minor + "." + patch;
    }
}
