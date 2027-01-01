package com.minecolonies.core.entity.pathfinding.roads;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The road marks around the player, as last sent by the server. Only used to outline them.
 */
public final class ClientRoadMarks
{
    @Nullable
    private static ResourceKey<Level> dimension = null;

    private static List<RoadMarks.MarkedPos> marks = List.of();

    private ClientRoadMarks()
    {
    }

    /**
     * Replace the known marks.
     *
     * @param newDimension the dimension they are in.
     * @param newMarks     the marks.
     */
    public static void set(final ResourceKey<Level> newDimension, final List<RoadMarks.MarkedPos> newMarks)
    {
        dimension = newDimension;
        marks = List.copyOf(newMarks);
    }

    /**
     * Get the known marks of a dimension.
     *
     * @param current the dimension.
     * @return the marks.
     */
    public static List<RoadMarks.MarkedPos> get(final ResourceKey<Level> current)
    {
        return current.equals(dimension) ? marks : List.of();
    }

    /**
     * Forget everything, when leaving a world.
     */
    public static void clear()
    {
        dimension = null;
        marks = List.of();
    }
}
