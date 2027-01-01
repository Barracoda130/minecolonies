package com.minecolonies.core.entity.pathfinding.roads;

import com.minecolonies.api.util.constant.Constants;
import com.minecolonies.core.MineColonies;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.core.util.WorkerUtil;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

/**
 * Stores which positions of a level are roads or curbs, either set automatically or manually by a player. Modified on the server thread only, but read by the pathfinding threads.
 */
public class RoadMarks extends SavedData
{
    /**
     * World save data name.
     */
    public static final String NAME = new ResourceLocation(Constants.MOD_ID, "road_marks").toDebugFileName();

    /**
     * Saved data factory.
     */
    public static final SavedData.Factory<RoadMarks> FACTORY = new SavedData.Factory<>(RoadMarks::new, RoadMarks::load);

    private static final String TAG_BLOCKS = "blocks";
    private static final String TAG_CHUNKS = "chunks";
    private static final String TAG_POS    = "pos";
    private static final String TAG_MARKS  = "marks";

    /*
     * Layout of the saved int of a mark: bit 0 is the low bit of the type, bits 1-20 the block index, bits 21-23 the high bits of the type, bit 24 whether it was set manually.
     */
    private static final int BLOCK_INDEX_MASK = 0xFFFFF;
    private static final int TYPE_HIGH_SHIFT  = 21;
    private static final int TYPE_HIGH_MASK   = 0x7;
    private static final int MANUAL_BIT       = 1 << 24;

    /**
     * A single mark, only valid as long as the block at its position is still the same.
     *
     * @param block  the marked block.
     * @param type   the type of the mark.
     * @param manual whether a player set it.
     */
    private record Mark(Block block, RoadMarkType type, boolean manual)
    {
    }

    /**
     * A mark which is currently valid.
     *
     * @param pos    the marked position.
     * @param type   the type of the mark.
     * @param manual whether a player set it.
     */
    public record MarkedPos(BlockPos pos, RoadMarkType type, boolean manual)
    {
    }

    /**
     * Marks by chunk. The maps within are never modified after being added here, changes replace them, so that they are safe to read from other threads.
     */
    private final Map<Long, Int2ObjectMap<Mark>> chunks = new ConcurrentHashMap<>();

    /**
     * Where the roads are within their cross-section, kept up to date with the marks.
     */
    private final RoadLanes lanes = new RoadLanes();

    /**
     * Get the marks of a level, must be called from the server thread.
     *
     * @param level the level to get them for.
     * @return the marks, or null if there are none or the feature is disabled.
     */
    @Nullable
    public static RoadMarks get(final Level level)
    {
        if (level instanceof ServerLevel serverLevel && MineColonies.getConfig().getServer().blueprintRoads.get())
        {
            return serverLevel.getDataStorage().get(FACTORY, NAME);
        }
        return null;
    }

    /**
     * Get the marks of a level, creates them if they do not exist yet. Must be called from the server thread.
     *
     * @param level the level to get them for.
     * @return the marks.
     */
    @NotNull
    public static RoadMarks getOrCreate(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    /**
     * Get where a position marked as road is within the cross-section of its road.
     *
     * @return the lane as understood by {@link RoadLanes}, or {@link RoadLanes#NO_LANE} if not marked as road.
     */
    public int getLane(final int x, final int y, final int z)
    {
        return lanes.get(x, y, z);
    }

    /**
     * Check if a block counts as road.
     *
     * @param marks the marks of the level, if there are any.
     * @param block the block at the position.
     * @return true if so.
     */
    public static boolean isRoad(@Nullable final RoadMarks marks, final int x, final int y, final int z, final Block block)
    {
        final RoadMarkType type = marks == null ? null : marks.getMark(x, y, z, block);
        return type == null ? WorkerUtil.isPathBlock(block) : type == RoadMarkType.ROAD;
    }

    /**
     * Get the type a position is marked as, as far as it matters for pathing.
     *
     * @param block the block currently at the position.
     * @return the type or null if not marked, or explicitly unmarked.
     */
    @Nullable
    public RoadMarkType getMark(final int x, final int y, final int z, final Block block)
    {
        final Mark mark = getValidMark(x, y, z, block);
        return mark == null || mark.type == RoadMarkType.UNMARKED ? null : mark.type;
    }

    /**
     * Get the stored mark of a position, including explicitly unmarked ones.
     *
     * @param pos   the position.
     * @param block the block currently at the position.
     * @return the mark or null if there is none.
     */
    @Nullable
    public MarkedPos getMarkedPos(final BlockPos pos, final Block block)
    {
        final Mark mark = getValidMark(pos.getX(), pos.getY(), pos.getZ(), block);
        return mark == null ? null : new MarkedPos(pos, mark.type, mark.manual);
    }

    /**
     * Get all valid marks around a position, within loaded chunks.
     *
     * @param level   the level to read the current blocks from.
     * @param center  the position to search around.
     * @param rangeXZ the max horizontal distance per axis.
     * @param rangeY  the max vertical distance.
     * @return the marks, including explicitly unmarked positions.
     */
    public List<MarkedPos> getMarksAround(final Level level, final BlockPos center, final int rangeXZ, final int rangeY)
    {
        final List<MarkedPos> result = new ArrayList<>();
        for (int chunkX = (center.getX() - rangeXZ) >> 4; chunkX <= (center.getX() + rangeXZ) >> 4; chunkX++)
        {
            for (int chunkZ = (center.getZ() - rangeXZ) >> 4; chunkZ <= (center.getZ() + rangeXZ) >> 4; chunkZ++)
            {
                final Int2ObjectMap<Mark> chunk = chunks.get(ChunkPos.asLong(chunkX, chunkZ));
                if (chunk == null || !WorldUtil.isChunkLoaded(level, chunkX, chunkZ))
                {
                    continue;
                }

                for (final Int2ObjectMap.Entry<Mark> entry : chunk.int2ObjectEntrySet())
                {
                    final int key = entry.getIntKey();
                    final BlockPos pos = new BlockPos(chunkX << 4 | key >> 4 & 15, key >> 8, chunkZ << 4 | key & 15);
                    if (Math.abs(pos.getX() - center.getX()) <= rangeXZ
                        && Math.abs(pos.getY() - center.getY()) <= rangeY
                        && Math.abs(pos.getZ() - center.getZ()) <= rangeXZ
                        && level.getBlockState(pos).getBlock() == entry.getValue().block)
                    {
                        result.add(new MarkedPos(pos, entry.getValue().type, entry.getValue().manual));
                    }
                }
            }
        }
        return result;
    }

    /**
     * Changes the automatic marks of several positions at once. Manual marks stay, unless their block changed.
     *
     * @param level   the level to read the current blocks from.
     * @param changes the new types by position, null values remove the mark.
     */
    public void setAutomatic(final Level level, final Map<BlockPos, RoadMarkType> changes)
    {
        modify(changes.keySet(), (pos, old) -> {
            final Block block = level.getBlockState(pos).getBlock();
            if (old != null && old.manual && old.block == block)
            {
                return old;
            }

            final RoadMarkType type = changes.get(pos);
            return type == null ? null : new Mark(block, type, false);
        });
    }

    /**
     * Sets the manual mark of several positions at once.
     *
     * @param level     the level to read the current blocks from.
     * @param positions the positions to mark.
     * @param type      the type to mark them as.
     * @return the number of positions which changed.
     */
    public int setManual(final Level level, final Collection<BlockPos> positions, final RoadMarkType type)
    {
        return modify(positions, (pos, old) -> new Mark(level.getBlockState(pos).getBlock(), type, true));
    }

    /**
     * Removes all marks of several positions at once, manual ones too.
     *
     * @param positions the positions to remove the marks of.
     */
    public void remove(final Collection<BlockPos> positions)
    {
        modify(positions, (pos, old) -> null);
    }

    @Nullable
    private Mark getValidMark(final int x, final int y, final int z, final Block block)
    {
        final Int2ObjectMap<Mark> chunk = chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
        if (chunk == null)
        {
            return null;
        }

        final Mark mark = chunk.get(toKey(x, y, z));
        return mark == null || mark.block != block ? null : mark;
    }

    /**
     * Replaces the maps of all chunks which have changes.
     *
     * @param positions the positions to change.
     * @param change    gets the new mark of a position from the old one, null for no mark.
     * @return the number of positions which changed.
     */
    private int modify(final Collection<BlockPos> positions, final BiFunction<BlockPos, Mark, Mark> change)
    {
        final Map<Long, Int2ObjectMap<Mark>> changed = new HashMap<>();
        int count = 0;
        for (final BlockPos pos : positions)
        {
            final long chunkKey = ChunkPos.asLong(pos);
            final int key = toKey(pos.getX(), pos.getY(), pos.getZ());
            final Int2ObjectMap<Mark> current = changed.containsKey(chunkKey) ? changed.get(chunkKey) : chunks.get(chunkKey);
            final Mark old = current == null ? null : current.get(key);
            final Mark mark = change.apply(pos, old);
            if (Objects.equals(old, mark))
            {
                continue;
            }

            final Int2ObjectMap<Mark> chunk = changed.computeIfAbsent(chunkKey,
              k -> current == null ? new Int2ObjectOpenHashMap<>() : new Int2ObjectOpenHashMap<>(current));
            if (mark == null)
            {
                chunk.remove(key);
            }
            else
            {
                chunk.put(key, mark);
            }
            count++;
        }

        lanes.update(changed.keySet(), key -> getRoadKeys(changed.containsKey(key) ? changed.get(key) : chunks.get(key)));

        changed.forEach((key, chunk) -> {
            if (chunk.isEmpty())
            {
                chunks.remove(key);
            }
            else
            {
                chunks.put(key, chunk);
            }
        });

        if (count > 0)
        {
            setDirty();
        }
        return count;
    }

    /**
     * Unique key of a position within its chunk.
     */
    private static int toKey(final int x, final int y, final int z)
    {
        return RoadLanes.toKey(x, y, z);
    }

    /**
     * Get the keys of the positions marked as road within a chunk.
     */
    private static IntSet getRoadKeys(@Nullable final Int2ObjectMap<Mark> chunk)
    {
        final IntSet result = new IntOpenHashSet();
        if (chunk != null)
        {
            for (final Int2ObjectMap.Entry<Mark> entry : chunk.int2ObjectEntrySet())
            {
                if (entry.getValue().type == RoadMarkType.ROAD)
                {
                    result.add(entry.getIntKey());
                }
            }
        }
        return result;
    }

    @NotNull
    @Override
    public CompoundTag save(@NotNull final CompoundTag compound, @NotNull final HolderLookup.Provider provider)
    {
        final List<Block> blocks = new ArrayList<>();
        final ListTag chunkList = new ListTag();
        for (final Map.Entry<Long, Int2ObjectMap<Mark>> entry : chunks.entrySet())
        {
            final int[] marks = new int[entry.getValue().size() * 2];
            int index = 0;
            for (final Int2ObjectMap.Entry<Mark> markEntry : entry.getValue().int2ObjectEntrySet())
            {
                final Mark mark = markEntry.getValue();
                int blockIndex = blocks.indexOf(mark.block);
                if (blockIndex == -1)
                {
                    blockIndex = blocks.size();
                    blocks.add(mark.block);
                }

                marks[index++] = markEntry.getIntKey();
                final int type = mark.type.ordinal();
                marks[index++] = (type & 1) | blockIndex << 1 | (type >> 1) << TYPE_HIGH_SHIFT | (mark.manual ? MANUAL_BIT : 0);
            }

            final CompoundTag chunkTag = new CompoundTag();
            chunkTag.putLong(TAG_POS, entry.getKey());
            chunkTag.putIntArray(TAG_MARKS, marks);
            chunkList.add(chunkTag);
        }

        final ListTag blockList = new ListTag();
        for (final Block block : blocks)
        {
            blockList.add(StringTag.valueOf(BuiltInRegistries.BLOCK.getKey(block).toString()));
        }

        compound.put(TAG_BLOCKS, blockList);
        compound.put(TAG_CHUNKS, chunkList);
        return compound;
    }

    /**
     * Load marks from nbt.
     */
    private static RoadMarks load(final CompoundTag compound, final HolderLookup.Provider provider)
    {
        final List<Block> blocks = new ArrayList<>();
        for (final Tag tag : compound.getList(TAG_BLOCKS, Tag.TAG_STRING))
        {
            final ResourceLocation id = ResourceLocation.tryParse(tag.getAsString());
            blocks.add(id == null ? Blocks.AIR : BuiltInRegistries.BLOCK.get(id));
        }

        final RoadMarks result = new RoadMarks();
        for (final Tag tag : compound.getList(TAG_CHUNKS, Tag.TAG_COMPOUND))
        {
            final CompoundTag chunkTag = (CompoundTag) tag;
            final int[] marks = chunkTag.getIntArray(TAG_MARKS);
            final Int2ObjectMap<Mark> chunk = new Int2ObjectOpenHashMap<>();
            for (int i = 0; i + 1 < marks.length; i += 2)
            {
                final int value = marks[i + 1];
                final int blockIndex = value >>> 1 & BLOCK_INDEX_MASK;
                final int type = value & 1 | (value >>> TYPE_HIGH_SHIFT & TYPE_HIGH_MASK) << 1;
                // Blocks of removed mods load as air, unknown types may come from newer versions
                if (blockIndex < blocks.size() && blocks.get(blockIndex) != Blocks.AIR && type < RoadMarkType.values().length)
                {
                    chunk.put(marks[i], new Mark(blocks.get(blockIndex), RoadMarkType.values()[type], (value & MANUAL_BIT) != 0));
                }
            }

            if (!chunk.isEmpty())
            {
                result.chunks.put(chunkTag.getLong(TAG_POS), chunk);
            }
        }
        result.lanes.update(result.chunks.keySet(), key -> getRoadKeys(result.chunks.get(key)));
        return result;
    }
}
