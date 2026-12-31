package com.minecolonies.core.network.messages.client;

import com.ldtteam.common.network.AbstractClientPlayMessage;
import com.ldtteam.common.network.PlayMessageType;
import com.minecolonies.api.util.constant.Constants;
import com.minecolonies.core.entity.pathfinding.roads.ClientRoadMarks;
import com.minecolonies.core.entity.pathfinding.roads.RoadMarkType;
import com.minecolonies.core.entity.pathfinding.roads.RoadMarks;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Sends the road marks around a player, to be outlined while holding the road scepter.
 */
public class RoadMarkOverlayMessage extends AbstractClientPlayMessage
{
    public static final PlayMessageType<?> TYPE = PlayMessageType.forClient(Constants.MOD_ID, "road_mark_overlay", RoadMarkOverlayMessage::new);

    /**
     * Dimension of the marks.
     */
    private final ResourceKey<Level> dimension;

    /**
     * The marks.
     */
    private final List<RoadMarks.MarkedPos> marks;

    /**
     * Create a new message.
     *
     * @param dimension the dimension of the marks.
     * @param marks     the marks.
     */
    public RoadMarkOverlayMessage(final ResourceKey<Level> dimension, final List<RoadMarks.MarkedPos> marks)
    {
        super(TYPE);
        this.dimension = dimension;
        this.marks = marks;
    }

    protected RoadMarkOverlayMessage(final RegistryFriendlyByteBuf buf, final PlayMessageType<?> type)
    {
        super(buf, type);
        dimension = buf.readResourceKey(Registries.DIMENSION);
        marks = buf.readList(b -> new RoadMarks.MarkedPos(b.readBlockPos(), b.readEnum(RoadMarkType.class), b.readBoolean()));
    }

    @Override
    protected void toBytes(final RegistryFriendlyByteBuf buf)
    {
        buf.writeResourceKey(dimension);
        buf.writeCollection(marks, (b, mark) -> {
            b.writeBlockPos(mark.pos());
            b.writeEnum(mark.type());
            b.writeBoolean(mark.manual());
        });
    }

    @Override
    public void onExecute(final IPayloadContext ctxIn, final Player player)
    {
        ClientRoadMarks.set(dimension, marks);
    }
}
