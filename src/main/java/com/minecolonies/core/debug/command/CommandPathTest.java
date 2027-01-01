package com.minecolonies.core.debug.command;

import com.minecolonies.core.commands.commandTypes.IMCCommand;
import com.minecolonies.core.commands.commandTypes.IMCOPCommand;
import com.minecolonies.core.debug.pathtest.PathTestRun;
import com.minecolonies.core.debug.pathtest.PathTestTool;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import static com.minecolonies.api.util.constant.translation.CommandTranslationConstants.*;

/**
 * Command to get the tool which selects starts and ends of paths to test, and to send citizens along them.
 */
public class CommandPathTest implements IMCOPCommand
{
    private static final String COUNT_ARG = "count";

    /**
     * Most citizens to send along each path.
     */
    private static final int MAX_COUNT = 100;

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
     * Sends citizens along all paths.
     */
    private int onRun(final CommandContext<CommandSourceStack> context)
    {
        if (!(context.getSource().getEntity() instanceof final ServerPlayer player))
        {
            return 0;
        }

        final int count = IntegerArgumentType.getInteger(context, COUNT_ARG);
        if (!PathTestRun.start(player, count))
        {
            context.getSource().sendFailure(Component.translatable(COMMAND_PATH_TEST_NO_PATHS));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable(COMMAND_PATH_TEST_STARTED, count), true);
        return 1;
    }

    /**
     * Stops the citizens early.
     */
    private int onStop(final CommandContext<CommandSourceStack> context)
    {
        if (!PathTestRun.stop())
        {
            context.getSource().sendFailure(Component.translatable(COMMAND_PATH_TEST_NOT_RUNNING));
            return 0;
        }
        return 1;
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> build()
    {
        return IMCCommand.newLiteral(getName())
                 .executes(this::checkPreConditionAndExecute)
                 .then(IMCCommand.newLiteral("run")
                         .then(IMCCommand.newArgument(COUNT_ARG, IntegerArgumentType.integer(1, MAX_COUNT))
                                 .executes(context -> checkPreConditionAndExecute(context, this::onRun))))
                 .then(IMCCommand.newLiteral("stop").executes(context -> checkPreConditionAndExecute(context, this::onStop)));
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
