package com.minecolonies.core.debug.pathtest;

import com.minecolonies.core.debug.messages.PathTestsMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.minecolonies.api.util.constant.translation.ToolTranslationConstants.*;

/**
 * The tool to select path tests with: a marked vanilla item, right click sets the start and left click the end.
 */
public class PathTestTool
{
    /**
     * Custom data tag which marks an item as the tool.
     */
    private static final String TAG_PATH_TEST_TOOL = "minecolonies_path_test_tool";

    /**
     * A held button keeps sending clicks, up to this many ticks apart. Those must not undo the first one.
     */
    private static final int HELD_CLICK_INTERVAL = 8;

    /**
     * Server tick of the last right and left click of each player.
     */
    private static final Map<UUID, Integer> LAST_START_CLICK = new HashMap<>();
    private static final Map<UUID, Integer> LAST_END_CLICK   = new HashMap<>();

    private PathTestTool()
    {
        // Intentionally left empty
    }

    /**
     * Create the tool.
     *
     * @return the new stack.
     */
    @NotNull
    public static ItemStack create()
    {
        final ItemStack stack = new ItemStack(Items.GOLDEN_HOE);
        final CompoundTag tag = new CompoundTag();
        tag.putBoolean(TAG_PATH_TEST_TOOL, true);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, Component.translatable(TOOL_PATH_TEST_NAME).withStyle(style -> style.withItalic(false)));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
          createLore(TOOL_PATH_TEST_LORE_START, ChatFormatting.GREEN),
          createLore(TOOL_PATH_TEST_LORE_END, ChatFormatting.RED),
          createLore(TOOL_PATH_TEST_LORE_REMOVE, ChatFormatting.GRAY))));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stack;
    }

    private static MutableComponent createLore(final String key, final ChatFormatting color)
    {
        return Component.translatable(key).withStyle(style -> style.withItalic(false).withColor(color));
    }

    /**
     * Check if an item is the tool.
     *
     * @param stack the item.
     * @return true if so.
     */
    public static boolean isTool(@NotNull final ItemStack stack)
    {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(TAG_PATH_TEST_TOOL);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(@NotNull final PlayerInteractEvent.RightClickBlock event)
    {
        if (event.getHand() == InteractionHand.MAIN_HAND && isTool(event.getItemStack()))
        {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getEntity() instanceof final ServerPlayer player)
            {
                onClick(player, event.getPos(), true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(@NotNull final PlayerInteractEvent.LeftClickBlock event)
    {
        if (event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START && isTool(event.getItemStack()))
        {
            event.setCanceled(true);
            if (event.getEntity() instanceof final ServerPlayer player)
            {
                onClick(player, event.getPos(), false);
            }
        }
    }

    /**
     * Players only know the paths of the dimension they are in, so send them whenever they enter one.
     */
    @SubscribeEvent
    public static void onEntityJoinLevel(@NotNull final EntityJoinLevelEvent event)
    {
        if (event.getEntity() instanceof final ServerPlayer player && event.getLevel() instanceof final ServerLevel level)
        {
            createMessage(level).sendToPlayer(player);
        }
    }

    /**
     * Removes the path at the clicked block, or else selects the block as start or end.
     */
    private static void onClick(final ServerPlayer player, final BlockPos pos, final boolean isStart)
    {
        final int tick = player.server.getTickCount();
        final Integer lastTick = (isStart ? LAST_START_CLICK : LAST_END_CLICK).put(player.getUUID(), tick);
        if (lastTick != null && tick >= lastTick && tick - lastTick < HELD_CLICK_INTERVAL)
        {
            return;
        }

        final ServerLevel level = player.serverLevel();
        final PathTestSaveData data = PathTestSaveData.get(level);
        final PathTest removed = data.removeAt(pos);
        if (removed != null)
        {
            player.displayClientMessage(Component.translatable(TOOL_PATH_TEST_REMOVED, removed.getLetters()), true);
        }
        else
        {
            final PathTest test = data.select(pos, isStart);
            final String message = test.isComplete() ? TOOL_PATH_TEST_COMPLETE : isStart ? TOOL_PATH_TEST_START_SET : TOOL_PATH_TEST_END_SET;
            player.displayClientMessage(Component.translatable(message, test.getLetters()), true);
        }

        createMessage(level).sendToPlayer(level.players());
    }

    private static PathTestsMessage createMessage(final ServerLevel level)
    {
        return new PathTestsMessage(level.dimension(), PathTestSaveData.get(level).getTests());
    }
}
