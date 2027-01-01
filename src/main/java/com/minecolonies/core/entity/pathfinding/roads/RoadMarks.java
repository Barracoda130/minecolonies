package com.minecolonies.core.entity.pathfinding.roads;

import com.minecolonies.api.util.constant.Constants;
import com.minecolonies.core.MineColonies;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stores which positions of a level are roads or curbs. Modified on the server thread only, but read by the pathfinding threads.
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

    /**
     * A single mark, only valid as long as the block at its position is still the same.
     *
     * @param block the marked block.
     * @param type  the type of the mark.
     */
    private record Mark(Block block, RoadMarkType type)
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
     * Get the type a position is marked as.
     *
     * @param block the block currently at the position.
     * @return the type or null if not marked.
     */
    @Nullable
    public RoadMarkType getMark(final int x, final int y, final int z, final Block block)
    {
        final Int2ObjectMap<Mark> chunk = chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
        if (chunk == null)
        {
            return null;
        }

        final Mark mark = chunk.get(toKey(x, y, z));
        return mark == null || mark.block != block ? null : mark.type;
    }

    /**
     * Changes the marks of several positions at once.
     *
     * @param level   the level to read the current blocks from.
     * @param changes the new types by position, null values remove the mark.
     */
    public void update(final Level level, final Map<BlockPos, RoadMarkType> changes)
    {
        final Map<Long, Int2ObjectMap<Mark>> changed = new HashMap<>();
        for (final Map.Entry<BlockPos, RoadMarkType> entry : changes.entrySet())
        {
            final BlockPos pos = entry.getKey();
            final Int2ObjectMap<Mark> chunk = changed.computeIfAbsent(ChunkPos.asLong(pos), key -> {
                final Int2ObjectMap<Mark> existing = chunks.get(key);
                return existing == null ? new Int2ObjectOpenHashMap<>() : new Int2ObjectOpenHashMap<>(existing);
            });

            final int key = toKey(pos.getX(), pos.getY(), pos.getZ());
            if (entry.getValue() == null)
            {
                chunk.remove(key);
            }
            else
            {
                chunk.put(key, new Mark(level.getBlockState(pos).getBlock(), entry.getValue()));
            }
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
        setDirty();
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
                marks[index++] = blockIndex << 1 | (mark.type == RoadMarkType.CURB ? 1 : 0);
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
                final int blockIndex = marks[i + 1] >> 1;
                // Blocks of removed mods load as air
                if (blockIndex >= 0 && blockIndex < blocks.size() && blocks.get(blockIndex) != Blocks.AIR)
                {
                    chunk.put(marks[i], new Mark(blocks.get(blockIndex), (marks[i + 1] & 1) == 1 ? RoadMarkType.CURB : RoadMarkType.ROAD));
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
