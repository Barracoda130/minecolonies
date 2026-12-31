package com.minecolonies.core.entity.pathfinding.roads;

import com.ldtteam.structurize.blocks.ModBlocks;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.minecolonies.api.colony.workorders.IWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.configuration.ServerConfiguration;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Marks the blocks of road blueprints for pathing.
 */
public final class BlueprintRoads
{
    /**
     * Bridges have no curbs, but often parts at their ends which look like it.
     */
    private static final String BRIDGE = "bridge";

    private BlueprintRoads()
    {
    }

    /**
     * Updates the marks after a builder finished a workorder, does nothing if it is not for a road.
     *
     * @param level     the level.
     * @param workOrder the finished workorder.
     */
    public static void onWorkOrderCompleted(final Level level, final IWorkOrder workOrder)
    {
        if (level instanceof ServerLevel serverLevel
            && workOrder instanceof WorkOrderDecoration
            && MineColonies.getConfig().getServer().blueprintRoads.get()
            && isRoad(workOrder.getStructurePath()))
        {
            updateMarks(serverLevel, workOrder.getBlueprint(), workOrder.getLocation(), hasCurbs(workOrder.getStructurePath()), workOrder.getWorkOrderType() == WorkOrderType.REMOVE);
        }
    }

    /**
     * Updates the marks for a placed or removed blueprint.
     *
     * @param level     the level.
     * @param blueprint the blueprint, in the rotation it got placed in.
     * @param location  the position of its anchor.
     * @param hasCurbs  whether to look for curbs.
     * @param remove    whether it got removed.
     */
    public static void updateMarks(final ServerLevel level, final Blueprint blueprint, final BlockPos location, final boolean hasCurbs, final boolean remove)
    {
        final BlockPos origin = location.subtract(blueprint.getPrimaryBlockOffset());
        if (remove)
        {
            RoadMarks.getOrCreate(level).remove(getBlockPositions(blueprint, origin));
            return;
        }

        final Map<BlockPos, RoadMarkType> changes = new HashMap<>();
        for (final Map.Entry<BlockPos, RoadMarkType> entry : RoadClassifier.classify(blueprint, hasCurbs).entrySet())
        {
            final BlockPos pos = origin.offset(entry.getKey());
            changes.put(pos, level.getBlockState(pos).isAir() ? null : entry.getValue());
        }

        if (!changes.isEmpty())
        {
            RoadMarks.getOrCreate(level).setAutomatic(level, changes);
        }
    }

    /**
     * Gets the world positions of everything the blueprint consists of, without air and placeholders.
     */
    private static List<BlockPos> getBlockPositions(final Blueprint blueprint, final BlockPos origin)
    {
        final List<BlockPos> positions = new ArrayList<>();
        for (final BlockPos pos : BlockPos.betweenClosed(0, 0, 0, blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1))
        {
            final BlockState state = blueprint.getBlockState(pos);
            if (!state.isAir()
                && !state.is(ModBlocks.blockSubstitution.get())
                && !state.is(ModBlocks.blockSolidSubstitution.get())
                && !state.is(ModBlocks.blockFluidSubstitution.get()))
            {
                positions.add(origin.offset(pos));
            }
        }
        return positions;
    }

    /**
     * Checks if a blueprint is a road, depending on its path.
     *
     * @param path path of the blueprint within its style pack.
     * @return true if so.
     */
    public static boolean isRoad(final String path)
    {
        final ServerConfiguration config = MineColonies.getConfig().getServer();
        // "broad" is not a road
        final String name = "/" + path.toLowerCase(Locale.ROOT).replace('\\', '/').replace("broad", "");
        return containsAny(name, config.blueprintRoadWords.get()) && !containsAny(name, config.blueprintRoadExcludedWords.get());
    }

    /**
     * Checks if a road blueprint may have curbs, depending on its path.
     *
     * @param path path of the blueprint within its style pack.
     * @return true if so.
     */
    public static boolean hasCurbs(final String path)
    {
        return !path.toLowerCase(Locale.ROOT).contains(BRIDGE);
    }

    private static boolean containsAny(final String name, final List<? extends String> words)
    {
        for (final String word : words)
        {
            if (!word.isEmpty() && name.contains(word.toLowerCase(Locale.ROOT)))
            {
                return true;
            }
        }
        return false;
    }
}
