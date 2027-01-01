package com.minecolonies.core.debug.messages;

import com.ldtteam.common.network.AbstractClientPlayMessage;
import com.ldtteam.common.network.PlayMessageType;
import com.minecolonies.api.util.constant.Constants;
import com.minecolonies.core.client.render.worldevent.PathTestRenderer;
import com.minecolonies.core.debug.pathtest.PathTest;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Sends the path tests of a dimension, to be highlighted while holding the path test tool.
 */
public class PathTestsMessage extends AbstractClientPlayMessage
{
    public static final PlayMessageType<?> TYPE = PlayMessageType.forClient(Constants.MOD_ID, "path_tests", PathTestsMessage::new);

    /**
     * Dimension of the paths.
     */
    private final ResourceKey<Level> dimension;

    /**
     * All paths of the dimension.
     */
    private final List<PathTest> tests;

    public PathTestsMessage(final ResourceKey<Level> dimension, final List<PathTest> tests)
    {
        super(TYPE);
        this.dimension = dimension;
        this.tests = tests;
    }

    protected PathTestsMessage(final RegistryFriendlyByteBuf buf, final PlayMessageType<?> type)
    {
        super(buf, type);
        dimension = buf.readResourceKey(Registries.DIMENSION);
        tests = buf.readList(PathTest::read);
    }

    @Override
    protected void toBytes(final RegistryFriendlyByteBuf buf)
    {
        buf.writeResourceKey(dimension);
        buf.writeCollection(tests, PathTest::write);
    }

    @Override
    protected void onExecute(final IPayloadContext context, final Player player)
    {
        PathTestRenderer.setTests(dimension, tests);
    }
}
