package com.minecolonies.core.debug.command;

import com.minecolonies.core.commands.commandTypes.IMCOPCommand;
import com.minecolonies.core.debug.pathtest.PathTestTool;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import static com.minecolonies.api.util.constant.translation.CommandTranslationConstants.COMMAND_PATH_TEST_SUCCESS;

/**
 * Command to get the tool which selects starts and ends of paths to test.
 */
public class CommandPathTest implements IMCOPCommand
{
    @Override
    public int onExecute(final CommandContext<CommandSourceStack> context)
    {
        if (!(context.getSource().getEntity() instanceof final ServerPlayer player))
        {
            return 0;
        }

        final ItemStack tool = PathTestTool.create();
        if (!player.addItem(tool))
        {
            player.drop(tool, false);
        }
        context.getSource().sendSuccess(() -> Component.translatable(COMMAND_PATH_TEST_SUCCESS), true);
        return 1;
    }

    /**
     * Name string of the command.
     */
    @Override
    public String getName()
    {
        return "pathtest";
    }
}
