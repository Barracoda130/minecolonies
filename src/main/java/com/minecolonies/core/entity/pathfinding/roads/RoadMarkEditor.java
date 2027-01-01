package com.minecolonies.core.entity.pathfinding.roads;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.util.MessageUtils;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.network.messages.client.RoadMarkOverlayMessage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.*;

import static com.minecolonies.api.util.constant.translation.ToolTranslationConstants.*;

/**
 * Lets players change road marks, everything is checked here on the server.
 */
public final class RoadMarkEditor
{
    /**
     * Max number of blocks within a selected area.
     */
    public static final int MAX_AREA_VOLUME = 32768;

    /**
     * Range of the marks which get sent to players.
     */
    private static final int SYNC_RANGE_XZ = 32;
    private static final int SYNC_RANGE_Y  = 8;

    /**
     * Max number of marks sent to a player, the closest ones are preferred.
     */
    private static final int MAX_SYNCED_MARKS = 1024;

    /**
     * Min height of a collision shape to stand on, anything lower can be walked through.
     */
    private static final double MIN_SURFACE_HEIGHT = 0.4;

    /**
     * Min horizontal size of a collision shape to stand on.
     */
    private static final double MIN_SURFACE_WIDTH = 0.9;

    private RoadMarkEditor()
    {
    }

    /**
     * Marks a single block for a player.
     *
     * @param level  the level.
     * @param player the player doing it.
     * @param pos    the position to mark.
     * @param type   the type to mark it as.
     * @return the number of changed blocks.
     */
    public static int markBlock(final ServerLevel level, final Player player, final BlockPos pos, final RoadMarkType type)
    {
        if (!isEnabled(player) || !WorldUtil.isBlockLoaded(level, pos))
        {
            return 0;
        }

        if (!isWalkable(level, pos))
        {
            MessageUtils.format(TOOL_ROAD_SCEPTER_NOT_WALKABLE).sendTo(player);
            return 0;
        }

        if (!mayEdit(level, player, pos))
        {
            MessageUtils.format(TOOL_ROAD_SCEPTER_NO_PERMISSION).sendTo(player);
            return 0;
        }

        return apply(level, player, List.of(pos), type);
    }

    /**
     * Marks all walkable blocks of an area for a player.
     *
     * @param level  the level.
     * @param player the player doing it.
     * @param first  one corner of the area.
     * @param second the opposite corner.
     * @param type   the type to mark them as.
     * @return the number of changed blocks.
     */
    public static int markArea(final ServerLevel level, final Player player, final BlockPos first, final BlockPos second, final RoadMarkType type)
    {
        if (!isEnabled(player))
        {
            return 0;
        }

        final long volume = (Math.abs((long) first.getX() - second.getX()) + 1)
                              * (Math.abs((long) first.getY() - second.getY()) + 1)
                              * (Math.abs((long) first.getZ() - second.getZ()) + 1);
        if (volume > MAX_AREA_VOLUME)
        {
            MessageUtils.format(TOOL_ROAD_SCEPTER_AREA_TOO_BIG, volume, MAX_AREA_VOLUME).sendTo(player);
            return 0;
        }

        final List<BlockPos> positions = new ArrayList<>();
        final Map<Long, Boolean> allowedChunks = new HashMap<>();
        int skipped = 0;
        for (final BlockPos pos : BlockPos.betweenClosed(first, second))
        {
            if (WorldUtil.isBlockLoaded(level, pos) && isWalkable(level, pos))
            {
                if (allowedChunks.computeIfAbsent(ChunkPos.asLong(pos), key -> mayEdit(level, player, pos)))
                {
                    positions.add(pos.immutable());
                }
                else
                {
                    skipped++;
                }
            }
        }

        if (positions.isEmpty() && skipped > 0)
        {
            MessageUtils.format(TOOL_ROAD_SCEPTER_NO_PERMISSION).sendTo(player);
            return 0;
        }

        final int changed = apply(level, player, positions, type);
        if (skipped > 0)
        {
            MessageUtils.format(TOOL_ROAD_SCEPTER_SKIPPED, skipped).sendTo(player);
        }
        return changed;
    }

    /**
     * Sends the marks around a player to them, to be outlined.
     *
     * @param player the player.
     */
    public static void sendMarks(final ServerPlayer player)
    {
        final ServerLevel level = player.serverLevel();
        final RoadMarks marks = RoadMarks.get(level);
        final BlockPos center = player.blockPosition();
        List<RoadMarks.MarkedPos> nearby = marks == null ? List.of() : marks.getMarksAround(level, center, SYNC_RANGE_XZ, SYNC_RANGE_Y);
        if (nearby.size() > MAX_SYNCED_MARKS)
        {
            nearby.sort(Comparator.comparingDouble(mark -> mark.pos().distSqr(center)));
            nearby = nearby.subList(0, MAX_SYNCED_MARKS);
        }
        new RoadMarkOverlayMessage(level.dimension(), nearby).sendToPlayer(player);
    }

    /**
     * Checks if a citizen could stand on a block.
     *
     * @param level the level.
     * @param pos   the position of the block.
     * @return true if so.
     */
    public static boolean isWalkable(final ServerLevel level, final BlockPos pos)
    {
        final BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof LeavesBlock)
        {
            return false;
        }

        final VoxelShape shape = state.getCollisionShape(level, pos);
        return !shape.isEmpty()
          && shape.max(Direction.Axis.Y) >= MIN_SURFACE_HEIGHT
          && shape.max(Direction.Axis.Y) <= 1.0
          && shape.max(Direction.Axis.X) - shape.min(Direction.Axis.X) >= MIN_SURFACE_WIDTH
          && shape.max(Direction.Axis.Z) - shape.min(Direction.Axis.Z) >= MIN_SURFACE_WIDTH
          && isFree(level, pos.above())
          && isFree(level, pos.above(2));
    }

    private static boolean isFree(final ServerLevel level, final BlockPos pos)
    {
        final BlockState state = level.getBlockState(pos);
        final VoxelShape shape = state.getCollisionShape(level, pos);
        return state.getFluidState().isEmpty() && (shape.isEmpty() || shape.max(Direction.Axis.Y) < MIN_SURFACE_HEIGHT);
    }

    private static boolean isEnabled(final Player player)
    {
        if (MineColonies.getConfig().getServer().blueprintRoads.get())
        {
            return true;
        }

        MessageUtils.format(TOOL_ROAD_SCEPTER_DISABLED).sendTo(player);
        return false;
    }

    private static boolean mayEdit(final ServerLevel level, final Player player, final BlockPos pos)
    {
        final IColony colony = IColonyManager.getInstance().getColonyByPosFromWorld(level, pos);
        return colony != null && colony.getPermissions().hasPermission(player, Action.MANAGE_HUTS);
    }

    private static int apply(final ServerLevel level, final Player player, final List<BlockPos> positions, final RoadMarkType type)
    {
        final int changed = positions.isEmpty() ? 0 : RoadMarks.getOrCreate(level).setManual(level, positions, type);
        MessageUtils.format(TOOL_ROAD_SCEPTER_CHANGED, changed).sendTo(player);
        if (changed > 0 && player instanceof ServerPlayer serverPlayer)
        {
            sendMarks(serverPlayer);
        }
        return changed;
    }
}
