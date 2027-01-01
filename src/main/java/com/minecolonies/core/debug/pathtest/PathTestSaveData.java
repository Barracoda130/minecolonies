package com.minecolonies.core.debug.pathtest;

import com.minecolonies.api.util.constant.Constants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * The path tests of a dimension, saved with the world.
 */
public class PathTestSaveData extends SavedData
{
    /**
     * World save data name.
     */
    private static final String NAME = Constants.MOD_ID + "_path_tests";

    private static final String TAG_PATHS = "paths";
    private static final String TAG_ID    = "id";
    private static final String TAG_START = "start";
    private static final String TAG_END   = "end";

    private static final SavedData.Factory<PathTestSaveData> FACTORY = new SavedData.Factory<>(PathTestSaveData::new, PathTestSaveData::load);

    /**
     * All paths, at most one of which is incomplete.
     */
    private final List<PathTest> tests = new ArrayList<>();

    /**
     * Get the path tests of a dimension.
     *
     * @param level the dimension.
     * @return the save data.
     */
    @NotNull
    public static PathTestSaveData get(@NotNull final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    /**
     * @return all paths, including the one which is still being selected.
     */
    @NotNull
    public List<PathTest> getTests()
    {
        return List.copyOf(tests);
    }

    /**
     * Removes the path starting or ending at the given position.
     *
     * @param pos the position.
     * @return the removed path, or null if there is none.
     */
    public PathTest removeAt(@NotNull final BlockPos pos)
    {
        for (final PathTest test : tests)
        {
            if (test.contains(pos))
            {
                tests.remove(test);
                setDirty();
                return test;
            }
        }
        return null;
    }

    /**
     * Sets the start or end of the incomplete path, beginning a new path if there is none.
     *
     * @param pos     the position.
     * @param isStart true for the start, false for the end.
     * @return the changed path.
     */
    @NotNull
    public PathTest select(@NotNull final BlockPos pos, final boolean isStart)
    {
        PathTest pending = tests.stream().filter(test -> !test.isComplete()).findFirst().orElse(null);
        if (pending == null)
        {
            pending = new PathTest(getFreeId(), null, null);
        }
        else
        {
            tests.remove(pending);
        }

        final PathTest updated = isStart ? new PathTest(pending.id(), pos.immutable(), pending.end()) : new PathTest(pending.id(), pending.start(), pos.immutable());
        tests.add(updated);
        setDirty();
        return updated;
    }

    /**
     * @return the lowest unused id, so that letters of removed paths are used again.
     */
    private int getFreeId()
    {
        int id = 0;
        while (isUsed(id))
        {
            id++;
        }
        return id;
    }

    private boolean isUsed(final int id)
    {
        return tests.stream().anyMatch(test -> test.id() == id);
    }

    @NotNull
    @Override
    public CompoundTag save(@NotNull final CompoundTag tag, @NotNull final HolderLookup.Provider provider)
    {
        final ListTag list = new ListTag();
        for (final PathTest test : tests)
        {
            final CompoundTag compound = new CompoundTag();
            compound.putInt(TAG_ID, test.id());
            if (test.start() != null)
            {
                compound.put(TAG_START, NbtUtils.writeBlockPos(test.start()));
            }
            if (test.end() != null)
            {
                compound.put(TAG_END, NbtUtils.writeBlockPos(test.end()));
            }
            list.add(compound);
        }
        tag.put(TAG_PATHS, list);
        return tag;
    }

    private static PathTestSaveData load(final CompoundTag tag, final HolderLookup.Provider provider)
    {
        final PathTestSaveData data = new PathTestSaveData();
        for (final Tag entry : tag.getList(TAG_PATHS, Tag.TAG_COMPOUND))
        {
            final CompoundTag compound = (CompoundTag) entry;
            data.tests.add(new PathTest(compound.getInt(TAG_ID),
              NbtUtils.readBlockPos(compound, TAG_START).orElse(null),
              NbtUtils.readBlockPos(compound, TAG_END).orElse(null)));
        }
        return data;
    }
}
