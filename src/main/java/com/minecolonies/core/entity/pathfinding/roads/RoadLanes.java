package com.minecolonies.core.entity.pathfinding.roads;

import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.ChunkPos;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongFunction;

/**
 * Where road positions are within the cross-section of their road, derived from the road marks and not saved. Modified on the server thread only, but read by the pathfinding threads.
 * <p>
 * The lane of a position holds the number of road positions next to it towards negative x, positive x, negative z and positive z.
 */
public class RoadLanes
{
    /**
     * Lane of a position which is not a road.
     */
    public static final int NO_LANE = -1;

    /**
     * Max positions counted to each side.
     */
    private static final int MAX_SCAN = 16;

    /**
     * Roads at least this wide along both axes are plazas or junctions, without lanes.
     */
    private static final int PLAZA_WIDTH = 16;

    private static final int SIDE_BITS = 5;
    private static final int SIDE_MASK = (1 << SIDE_BITS) - 1;

    /**
     * Lanes by chunk and position key. The maps within are never modified after being added here, changes replace them, so that they are safe to read from other threads.
     */
    private final Map<Long, Int2IntMap> chunks = new ConcurrentHashMap<>();

    /**
     * Get the lane of a position.
     *
     * @return the lane, or {@link #NO_LANE} if it is not a road.
     */
    public int get(final int x, final int y, final int z)
    {
        final Int2IntMap chunk = chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
        return chunk == null ? NO_LANE : chunk.get(toKey(x, y, z));
    }

    /**
     * Recalculates the lanes after road positions changed.
     *
     * @param changed the keys of the chunks which may have changed.
     * @param roadsOf gets the position keys of all road positions of a chunk.
     */
    public void update(final Collection<Long> changed, final LongFunction<IntSet> roadsOf)
    {
        final Map<Long, IntSet> roads = new HashMap<>();
        final LongFunction<IntSet> cachedRoads = key -> roads.computeIfAbsent(key, roadsOf::apply);

        // Counting to the side reaches into the next chunk, but never further
        final LongSet affected = new LongOpenHashSet();
        for (final long key : changed)
        {
            final Int2IntMap old = chunks.get(key);
            if (old == null ? cachedRoads.apply(key).isEmpty() : old.keySet().equals(cachedRoads.apply(key)))
            {
                continue;
            }

            final int chunkX = ChunkPos.getX(key);
            final int chunkZ = ChunkPos.getZ(key);
            affected.add(key);
            affected.add(ChunkPos.asLong(chunkX - 1, chunkZ));
            affected.add(ChunkPos.asLong(chunkX + 1, chunkZ));
            affected.add(ChunkPos.asLong(chunkX, chunkZ - 1));
            affected.add(ChunkPos.asLong(chunkX, chunkZ + 1));
        }

        for (final long key : affected)
        {
            final IntSet positions = cachedRoads.apply(key);
            if (positions.isEmpty())
            {
                chunks.remove(key);
                continue;
            }

            final Int2IntMap lanes = new Int2IntOpenHashMap(positions.size());
            lanes.defaultReturnValue(NO_LANE);
            for (final IntIterator iterator = positions.iterator(); iterator.hasNext(); )
            {
                final int position = iterator.nextInt();
                final int x = ChunkPos.getX(key) << 4 | position >> 4 & 15;
                final int y = position >> 8;
                final int z = ChunkPos.getZ(key) << 4 | position & 15;
                lanes.put(position, count(cachedRoads, x, y, z, -1, 0)
                                      | count(cachedRoads, x, y, z, 1, 0) << SIDE_BITS
                                      | count(cachedRoads, x, y, z, 0, -1) << 2 * SIDE_BITS
                                      | count(cachedRoads, x, y, z, 0, 1) << 3 * SIDE_BITS);
            }
            chunks.put(key, lanes);
        }
    }

    /**
     * Counts the connected road positions in a direction, which may go up or down a block per step.
     */
    private static int count(final LongFunction<IntSet> roads, int x, int y, int z, final int stepX, final int stepZ)
    {
        int count = 0;
        while (count < MAX_SCAN)
        {
            x += stepX;
            z += stepZ;
            final IntSet chunk = roads.apply(ChunkPos.asLong(x >> 4, z >> 4));
            if (!chunk.contains(toKey(x, y, z)))
            {
                if (chunk.contains(toKey(x, y + 1, z)))
                {
                    y++;
                }
                else if (chunk.contains(toKey(x, y - 1, z)))
                {
                    y--;
                }
                else
                {
                    break;
                }
            }
            count++;
        }
        return count;
    }

    /**
     * Unique key of a position within its chunk.
     */
    static int toKey(final int x, final int y, final int z)
    {
        return y << 8 | (x & 15) << 4 | z & 15;
    }

    /**
     * Get the width of the road across the direction of a step.
     *
     * @param lane the lane of the position stepped onto.
     * @param dX   the step along x.
     * @param dZ   the step along z.
     * @return the width, or 0 if there is no lane to keep to: not a road, a plaza or junction, or the step goes across the road.
     */
    public static int getWidth(final int lane, final int dX, final int dZ)
    {
        if (lane == NO_LANE)
        {
            return 0;
        }

        final int widthX = getSide(lane, 0) + getSide(lane, 1) + 1;
        final int widthZ = getSide(lane, 2) + getSide(lane, 3) + 1;
        if (Math.min(widthX, widthZ) >= PLAZA_WIDTH)
        {
            return 0;
        }

        final boolean acrossX = isAcrossX(lane, dX, dZ);
        final int along = Math.abs(acrossX ? dZ : dX);
        final int across = Math.abs(acrossX ? dX : dZ);
        return along == 0 || across > along ? 0 : acrossX ? widthX : widthZ;
    }

    /**
     * Get how far a position is from the middle of its road, only meaningful if {@link #getWidth} is not 0.
     *
     * @param lane the lane of the position stepped onto.
     * @param dX   the step along x.
     * @param dZ   the step along z.
     * @return the distance in blocks, positive to the right of the direction of travel.
     */
    public static double getOffset(final int lane, final int dX, final int dZ)
    {
        // Right of (dX, dZ) is (-dZ, dX)
        return isAcrossX(lane, dX, dZ)
                 ? (getSide(lane, 0) - getSide(lane, 1)) / 2.0 * -Integer.signum(dZ)
                 : (getSide(lane, 2) - getSide(lane, 3)) / 2.0 * Integer.signum(dX);
    }

    /**
     * Get how much a position of a road should be avoided, to keep citizens just right of the middle.
     *
     * @param width  the width of the road.
     * @param offset the distance from the middle, positive to the right of the direction of travel.
     * @return from 0 for the preferred positions to 1 for the worst ones.
     */
    public static double getAvoidance(final int width, final double offset)
    {
        if (width <= 2)
        {
            return 0;
        }

        if (width == 3)
        {
            return offset < 0 ? 1 : 0;
        }

        final double target = width % 2 == 0 ? 0.5 : 1;
        final double edge = (width - 1) / 2.0;
        return offset < target ? (target - offset) / (edge + target) : (offset - target) / (edge - target);
    }

    /**
     * Whether x is the axis across the road, which is the narrower one, or the one across the step if both are equally wide.
     */
    private static boolean isAcrossX(final int lane, final int dX, final int dZ)
    {
        final int widthX = getSide(lane, 0) + getSide(lane, 1);
        final int widthZ = getSide(lane, 2) + getSide(lane, 3);
        return widthX < widthZ || widthX == widthZ && Math.abs(dZ) >= Math.abs(dX);
    }

    private static int getSide(final int lane, final int side)
    {
        return lane >> side * SIDE_BITS & SIDE_MASK;
    }
}
