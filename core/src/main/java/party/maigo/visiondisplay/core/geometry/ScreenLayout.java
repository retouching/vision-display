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

package party.maigo.visiondisplay.core.geometry;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;

/**
 * Immutable physical layout of a screen: its {@link ScreenGeometry}, the block position, entity id and map id of each
 * map slot, and precomputed plane/center coordinates for viewer culling.
 *
 * <p>Instances are immutable and safe to share across threads.
 */
public final class ScreenLayout {
    private final ScreenGeometry geometry;
    private final List<MapSlot> slots;
    private final int[] entityIds;
    private final int[] mapIds;
    private final int normalX;
    private final int normalY;
    private final int normalZ;
    private final double centerX;
    private final double centerY;
    private final double centerZ;

    private ScreenLayout(
            ScreenGeometry geometry,
            List<MapSlot> slots,
            int[] entityIds,
            int[] mapIds,
            int normalX,
            int normalY,
            int normalZ,
            double centerX,
            double centerY,
            double centerZ) {
        this.geometry = geometry;
        this.slots = slots;
        this.entityIds = entityIds;
        this.mapIds = mapIds;
        this.normalX = normalX;
        this.normalY = normalY;
        this.normalZ = normalZ;
        this.centerX = centerX;
        this.centerY = centerY;
        this.centerZ = centerZ;
    }

    /**
     * Builds a screen layout using consecutive entity and map ids starting at {@code firstEntityId} and
     * {@code firstMapId}.
     *
     * @param geometry the screen geometry
     * @param firstEntityId the entity id of map index {@code 0}
     * @param firstMapId the map id of map index {@code 0}
     * @return the computed layout
     * @throws IllegalArgumentException if the id ranges overflow {@code int}
     */
    public static ScreenLayout create(ScreenGeometry geometry, int firstEntityId, int firstMapId) {
        Objects.requireNonNull(geometry, "geometry");

        int mapCount = geometry.mapCount();

        try {
            Math.addExact(firstEntityId, mapCount - 1);
            Math.addExact(firstMapId, mapCount - 1);
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("entity or map id range overflows int", overflow);
        }

        int[] entityIds = new int[mapCount];
        int[] mapIds = new int[mapCount];

        for (int i = 0; i < mapCount; i++) {
            entityIds[i] = firstEntityId + i;
            mapIds[i] = firstMapId + i;
        }

        return build(geometry, entityIds, mapIds);
    }

    /**
     * Builds a screen layout using explicit entity and map id arrays of length {@code geometry.mapCount()}.
     *
     * @param geometry the screen geometry
     * @param entityIds the entity ids in linear map order
     * @param mapIds the map ids in linear map order
     * @return the computed layout
     * @throws IllegalArgumentException if either array length differs from {@code geometry.mapCount()}
     */
    public static ScreenLayout create(ScreenGeometry geometry, int[] entityIds, int[] mapIds) {
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(entityIds, "entityIds");
        Objects.requireNonNull(mapIds, "mapIds");

        int mapCount = geometry.mapCount();
        if (entityIds.length != mapCount || mapIds.length != mapCount) {
            throw new IllegalArgumentException("id array lengths must match map count " + mapCount + ": entityIds="
                    + entityIds.length + ", mapIds=" + mapIds.length);
        }

        return build(geometry, entityIds.clone(), mapIds.clone());
    }

    private static ScreenLayout build(ScreenGeometry geometry, int[] entityIds, int[] mapIds) {
        Basis basis = basisOf(geometry.facing());

        int columns = geometry.columns();
        int rows = geometry.rows();
        int mapCount = geometry.mapCount();
        List<MapSlot> slots = new ArrayList<>(mapCount);

        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < columns; col++) {
                int index = row * columns + col;
                int x = Math.addExact(geometry.originX(), Math.addExact(col * basis.colDx(), row * basis.rowDx()));
                int y = Math.addExact(geometry.originY(), Math.addExact(col * basis.colDy(), row * basis.rowDy()));
                int z = Math.addExact(geometry.originZ(), Math.addExact(col * basis.colDz(), row * basis.rowDz()));

                slots.add(new MapSlot(index, col, row, new BlockPosition(x, y, z), entityIds[index], mapIds[index]));
            }
        }

        double halfCols = (columns - 1) * 0.5;
        double halfRows = (rows - 1) * 0.5;
        double centerX = geometry.originX() + 0.5 + halfCols * basis.colDx() + halfRows * basis.rowDx();
        double centerY = geometry.originY() + 0.5 + halfCols * basis.colDy() + halfRows * basis.rowDy();
        double centerZ = geometry.originZ() + 0.5 + halfCols * basis.colDz() + halfRows * basis.rowDz();

        return new ScreenLayout(
                geometry,
                List.copyOf(slots),
                entityIds,
                mapIds,
                basis.nx(),
                basis.ny(),
                basis.nz(),
                centerX,
                centerY,
                centerZ);
    }

    private static Basis basisOf(ScreenFacing facing) {
        if (facing == ScreenFacing.NORTH) {
            return new Basis(-1, 0, 0, 0, -1, 0, 0, 0, -1);
        }
        if (facing == ScreenFacing.SOUTH) {
            return new Basis(1, 0, 0, 0, -1, 0, 0, 0, 1);
        }
        if (facing == ScreenFacing.EAST) {
            return new Basis(0, 0, -1, 0, -1, 0, 1, 0, 0);
        }
        if (facing == ScreenFacing.WEST) {
            return new Basis(0, 0, 1, 0, -1, 0, -1, 0, 0);
        }
        if (facing == ScreenFacing.UP) {
            return new Basis(1, 0, 0, 0, 0, 1, 0, 1, 0);
        }
        return new Basis(1, 0, 0, 0, 0, -1, 0, -1, 0);
    }

    private record Basis(int colDx, int colDy, int colDz, int rowDx, int rowDy, int rowDz, int nx, int ny, int nz) {}

    /**
     * Returns the underlying screen geometry.
     *
     * @return the screen geometry
     */
    public ScreenGeometry geometry() {
        return geometry;
    }

    /**
     * Returns the number of map columns.
     *
     * @return the width in maps
     */
    public int columns() {
        return geometry.columns();
    }

    /**
     * Returns the number of map rows.
     *
     * @return the height in maps
     */
    public int rows() {
        return geometry.rows();
    }

    /**
     * Returns the total number of maps ({@code columns * rows}).
     *
     * @return the map count
     */
    public int mapCount() {
        return mapIds.length;
    }

    /**
     * Returns all map slots in linear order ({@code row * columns + column}).
     *
     * @return an immutable list of map slots
     */
    public List<MapSlot> slots() {
        return slots;
    }

    /**
     * Returns the map slot at {@code (column, row)}.
     *
     * @param column the zero-based map column
     * @param row the zero-based map row
     * @return the map slot
     */
    public MapSlot slot(int column, int row) {
        if (column < 0 || column >= geometry.columns() || row < 0 || row >= geometry.rows()) {
            throw new IllegalArgumentException("slot out of bounds: (" + column + ", " + row + ") for "
                    + geometry.columns() + "x" + geometry.rows());
        }

        return slots.get(row * geometry.columns() + column);
    }

    /**
     * Returns the virtual entity id for linear map index {@code mapIndex}.
     *
     * @param mapIndex the linear map index
     * @return the entity id
     */
    public int entityId(int mapIndex) {
        return entityIds[mapIndex];
    }

    /**
     * Returns the virtual map id for linear map index {@code mapIndex}.
     *
     * @param mapIndex the linear map index
     * @return the map id
     */
    public int mapId(int mapIndex) {
        return mapIds[mapIndex];
    }

    /**
     * Returns the X component of the outward unit normal of the screen face.
     *
     * @return {@code -1}, {@code 0} or {@code 1}
     */
    public int normalX() {
        return normalX;
    }

    /**
     * Returns the Y component of the outward unit normal of the screen face.
     *
     * @return {@code -1}, {@code 0} or {@code 1}
     */
    public int normalY() {
        return normalY;
    }

    /**
     * Returns the Z component of the outward unit normal of the screen face.
     *
     * @return {@code -1}, {@code 0} or {@code 1}
     */
    public int normalZ() {
        return normalZ;
    }

    /**
     * Returns the signed distance from the screen plane along the outward face normal. Positive values are in front of
     * the screen, negative values are behind it.
     *
     * @param x the viewer X coordinate
     * @param y the viewer Y coordinate
     * @param z the viewer Z coordinate
     * @return the signed distance to the screen plane, in blocks
     */
    public double signedDistanceToPlane(double x, double y, double z) {
        return (x - centerX) * normalX + (y - centerY) * normalY + (z - centerZ) * normalZ;
    }

    /**
     * Returns whether the given world position lies on or in front of the screen plane.
     *
     * @param x the viewer X coordinate
     * @param y the viewer Y coordinate
     * @param z the viewer Z coordinate
     * @return {@code true} if the position is on the front side of the screen plane
     */
    public boolean isInFront(double x, double y, double z) {
        return signedDistanceToPlane(x, y, z) >= 0.0;
    }

    /**
     * Returns the squared Euclidean distance from the screen center to the given world position.
     *
     * @param x the viewer X coordinate
     * @param y the viewer Y coordinate
     * @param z the viewer Z coordinate
     * @return the squared distance in blocks squared
     */
    public double distanceSquaredTo(double x, double y, double z) {
        double dx = x - centerX;
        double dy = y - centerY;
        double dz = z - centerZ;

        return dx * dx + dy * dy + dz * dz;
    }
}
