package com.minecolonies.core.entity.pathfinding.roads;

import com.ldtteam.structurize.blockentities.interfaces.IBlueprintDataProviderBE;
import com.ldtteam.structurize.blocks.ModBlocks;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.blueprints.v1.BlueprintTagUtils;
import com.minecolonies.api.colony.workorders.IWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.configuration.ServerConfiguration;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import com.minecolonies.core.tileentities.TileEntityDecorationController;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.minecolonies.api.util.constant.SchematicTagConstants.TAG_NOT_PATH;
import static com.minecolonies.api.util.constant.SchematicTagConstants.TAG_PATH;

/**
 * Marks the blocks of road blueprints, and those tagged by the author of any blueprint, for pathing.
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
     * Updates the marks after a builder finished a workorder, does nothing if it is neither for a road nor has road tags.
     * Has to be called before the workorder updates the block entity of the anchor, which still knows the tags of the previous blueprint until then.
     *
     * @param level     the level.
     * @param workOrder the finished workorder.
     */
    public static void onWorkOrderCompleted(final Level level, final IWorkOrder workOrder)
    {
        final Boolean choice = workOrder instanceof WorkOrderDecoration decoration ? decoration.getRoad() : null;
        if (choice != null && level.getBlockEntity(workOrder.getLocation()) instanceof TileEntityDecorationController controller)
        {
            // Remember it for repairs and upgrades
            controller.setRoad(choice);
        }

        if (level instanceof ServerLevel serverLevel && MineColonies.getConfig().getServer().blueprintRoads.get())
        {
            final Blueprint blueprint = workOrder.getBlueprint();
            if (blueprint == null)
            {
                return;
            }

            final BlockPos location = workOrder.getLocation();
            final Set<BlockPos> previous = new HashSet<>(level.getBlockEntity(location) instanceof IBlueprintDataProviderBE anchor
                ? getTaggedMarks(anchor.getPositionedTags(), location).keySet()
                : Set.of());

            if (workOrder.getWorkOrderType() == WorkOrderType.REMOVE)
            {
                removeMarks(serverLevel, blueprint, location, previous);
                return;
            }

            final Map<BlockPos, RoadMarkType> marks = new HashMap<>();
            if (workOrder instanceof WorkOrderDecoration && (choice != null ? choice : isRoad(workOrder.getStructurePath())))
            {
                marks.putAll(detectMarks(blueprint, location, hasCurbs(workOrder.getStructurePath())));
            }
            marks.putAll(getTaggedMarks(BlueprintTagUtils.getBlueprintTags(blueprint), location));

            if (Boolean.FALSE.equals(choice))
            {
                // It may have been built as a road before
                previous.addAll(detectMarks(blueprint, location, hasCurbs(workOrder.getStructurePath())).keySet());
            }
            updateMarks(serverLevel, marks, previous);
        }
    }

    /**
     * Guesses which blocks of a road blueprint are road or curb.
     *
     * @param blueprint the blueprint, in the rotation it got placed in.
     * @param location  the position of its anchor.
     * @param hasCurbs  whether to look for curbs.
     * @return types by world position.
     */
    private static Map<BlockPos, RoadMarkType> detectMarks(final Blueprint blueprint, final BlockPos location, final boolean hasCurbs)
    {
        final BlockPos origin = location.subtract(blueprint.getPrimaryBlockOffset());
        final Map<BlockPos, RoadMarkType> marks = new HashMap<>();
        RoadClassifier.classify(blueprint, hasCurbs).forEach((pos, type) -> marks.put(origin.offset(pos), type));
        return marks;
    }

    /**
     * Gets the marks set by the author of a blueprint. If a block has both tags it is not a path.
     *
     * @param tags     the tags by position relative to the anchor, in the rotation the blueprint got placed in.
     * @param location the position of the anchor.
     * @return types by world position.
     */
    private static Map<BlockPos, RoadMarkType> getTaggedMarks(final Map<BlockPos, List<String>> tags, final BlockPos location)
    {
        final Map<BlockPos, RoadMarkType> marks = new HashMap<>();
        for (final Map.Entry<BlockPos, List<String>> entry : tags.entrySet())
        {
            if (entry.getValue().contains(TAG_NOT_PATH))
            {
                marks.put(location.offset(entry.getKey()), RoadMarkType.CURB);
            }
            else if (entry.getValue().contains(TAG_PATH))
            {
                marks.put(location.offset(entry.getKey()), RoadMarkType.ROAD);
            }
        }
        return marks;
    }

    /**
     * Updates the marks for a placed blueprint. Marks set manually by a player stay.
     *
     * @param level    the level.
     * @param marks    the marks of the blueprint by world position.
     * @param previous world positions which were tagged before, their marks are removed if they have no new one.
     */
    private static void updateMarks(final ServerLevel level, final Map<BlockPos, RoadMarkType> marks, final Set<BlockPos> previous)
    {
        final Map<BlockPos, RoadMarkType> changes = new HashMap<>();
        previous.forEach(pos -> changes.put(pos, null));
        marks.forEach((pos, type) -> changes.put(pos, level.getBlockState(pos).isAir() ? null : type));

        if (!changes.isEmpty())
        {
            RoadMarks.getOrCreate(level).setAutomatic(level, changes);
        }
    }

    /**
     * Removes all marks of a removed blueprint, including those set manually by a player.
     *
     * @param level     the level.
     * @param blueprint the blueprint, in the rotation it got placed in.
     * @param location  the position of its anchor.
     * @param previous  world positions which were tagged before.
     */
    private static void removeMarks(final ServerLevel level, final Blueprint blueprint, final BlockPos location, final Set<BlockPos> previous)
    {
        final RoadMarks marks = RoadMarks.get(level);
        if (marks != null)
        {
            final List<BlockPos> positions = getBlockPositions(blueprint, location.subtract(blueprint.getPrimaryBlockOffset()));
            positions.addAll(previous);
            marks.remove(positions);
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
