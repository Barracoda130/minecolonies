package com.minecolonies.core.debug.pathtest;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A start and end block to test pathfinding between. One of them is missing until the player has selected both.
 *
 * @param id    the id, unique within a dimension.
 * @param start the block to start at.
 * @param end   the block to go to.
 */
public record PathTest(int id, @Nullable BlockPos start, @Nullable BlockPos end)
{
    /**
     * @return true if both the start and end are set.
     */
    public boolean isComplete()
    {
        return start != null && end != null;
    }

    /**
     * Check if the given position is the start or end.
     *
     * @param pos the position.
     * @return true if so.
     */
    public boolean contains(@NotNull final BlockPos pos)
    {
        return pos.equals(start) || pos.equals(end);
    }

    /**
     * Get the letters shown for this path: A to Z, then AA, AB and so on.
     *
     * @return the letters.
     */
    @NotNull
    public String getLetters()
    {
        final StringBuilder letters = new StringBuilder();
        for (int i = id; i >= 0; i = i / 26 - 1)
        {
            letters.insert(0, (char) ('A' + i % 26));
        }
        return letters.toString();
    }

    /**
     * Write to a network buffer.
     *
     * @param buf  the buffer.
     * @param test the path to write.
     */
    public static void write(final FriendlyByteBuf buf, final PathTest test)
    {
        buf.writeVarInt(test.id);
        buf.writeNullable(test.start, (b, pos) -> b.writeBlockPos(pos));
        buf.writeNullable(test.end, (b, pos) -> b.writeBlockPos(pos));
    }

    /**
     * Read from a network buffer.
     *
     * @param buf the buffer.
     * @return the path.
     */
    public static PathTest read(final FriendlyByteBuf buf)
    {
        return new PathTest(buf.readVarInt(), buf.readNullable(b -> b.readBlockPos()), buf.readNullable(b -> b.readBlockPos()));
    }
}
