package com.minecolonies.core.items;

import com.ldtteam.structurize.component.ModDataComponents;
import com.ldtteam.structurize.items.AbstractItemWithPosSelector.PosSelection;
import com.minecolonies.api.items.IBlockOverlayItem;
import com.minecolonies.api.items.IScepter;
import com.minecolonies.api.items.component.RoadScepterMode;
import com.minecolonies.api.util.MessageUtils;
import com.minecolonies.core.entity.pathfinding.roads.ClientRoadMarks;
import com.minecolonies.core.entity.pathfinding.roads.RoadMarkEditor;
import com.minecolonies.core.entity.pathfinding.roads.RoadMarkType;
import com.minecolonies.core.entity.pathfinding.roads.RoadMarks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static com.minecolonies.api.util.constant.translation.ToolTranslationConstants.*;

/**
 * Road scepter, used to manually mark blocks as road or curb.
 */
public class ItemScepterRoad extends AbstractItemMinecolonies implements IBlockOverlayItem, IScepter
{
    private static final int GREEN_OVERLAY  = 0xFF00FF00;
    private static final int ORANGE_OVERLAY = 0xFFFFA500;
    private static final int GREY_OVERLAY   = 0xFF808080;
    private static final int WHITE_OVERLAY  = 0xFFFFFFFF;

    /**
     * Ticks between sending the nearby marks to the holding player.
     */
    private static final int SYNC_INTERVAL = 20;

    /**
     * Constructor.
     *
     * @param properties the properties.
     */
    public ItemScepterRoad(final Properties properties)
    {
        super("scepterroad",
          properties.stacksTo(1)
            .component(com.minecolonies.api.items.component.ModDataComponents.ROAD_SCEPTER_MODE, RoadScepterMode.EMPTY)
            .component(ModDataComponents.POS_SELECTION, PosSelection.EMPTY));
    }

    /**
     * Used instead of useOn, so that blocks which react to being clicked can be marked too.
     */
    @NotNull
    @Override
    public InteractionResult onItemUseFirst(@NotNull final ItemStack stack, @NotNull final UseOnContext context)
    {
        if (context.getLevel() instanceof ServerLevel level && context.getPlayer() != null)
        {
            final Player player = context.getPlayer();
            final RoadScepterMode mode = RoadScepterMode.readFromItemStack(stack);
            if (mode.area())
            {
                PosSelection.updateItemStack(stack, selection -> selection.setStartPos(context.getClickedPos()));
                applySelection(level, player, stack, TOOL_ROAD_SCEPTER_CORNER_B);
            }
            else
            {
                RoadMarkEditor.markBlock(level, player, context.getClickedPos(), mode.mark());
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public boolean canAttackBlock(@NotNull final BlockState state, @NotNull final Level world, @NotNull final BlockPos pos, @NotNull final Player player)
    {
        final ItemStack stack = player.getMainHandItem();
        if (world instanceof ServerLevel level && RoadScepterMode.readFromItemStack(stack).area())
        {
            PosSelection.updateItemStack(stack, selection -> selection.setEndpos(pos.immutable()));
            applySelection(level, player, stack, TOOL_ROAD_SCEPTER_CORNER_A);
        }

        return false;
    }

    @Override
    public float getDestroySpeed(@NotNull final ItemStack stack, @NotNull final BlockState state)
    {
        // Break attempts have to reach canAttackBlock at once in survival
        return Float.MAX_VALUE;
    }

    /**
     * Applies the selected area once both corners are set.
     *
     * @param pendingMessage message to show while the other corner is missing.
     */
    private static void applySelection(final ServerLevel level, final Player player, final ItemStack stack, final String pendingMessage)
    {
        final PosSelection selection = PosSelection.readFromItemStack(stack);
        if (!selection.hasSelection())
        {
            MessageUtils.format(pendingMessage).sendTo(player);
            return;
        }

        PosSelection.EMPTY.writeToItemStack(stack);
        RoadMarkEditor.markArea(level, player, selection.startPos().get(), selection.endPos().get(), RoadScepterMode.readFromItemStack(stack).mark());
    }

    @NotNull
    @Override
    public InteractionResultHolder<ItemStack> use(@NotNull final Level world, @NotNull final Player player, @NotNull final InteractionHand hand)
    {
        final ItemStack stack = player.getItemInHand(hand);
        if (!world.isClientSide)
        {
            final RoadScepterMode mode = RoadScepterMode.readFromItemStack(stack);
            if (player.isShiftKeyDown())
            {
                final RoadScepterMode toggled = new RoadScepterMode(mode.mark(), !mode.area());
                toggled.writeToItemStack(stack);
                PosSelection.EMPTY.writeToItemStack(stack);
                MessageUtils.format(TOOL_ROAD_SCEPTER_SELECTION, getSelectionName(toggled)).sendTo(player);
            }
            else
            {
                final RoadScepterMode next = new RoadScepterMode(RoadMarkType.values()[(mode.mark().ordinal() + 1) % RoadMarkType.values().length], mode.area());
                next.writeToItemStack(stack);
                MessageUtils.format(TOOL_ROAD_SCEPTER_MODE, getMarkName(next)).sendTo(player);
            }
        }

        return new InteractionResultHolder<>(InteractionResult.SUCCESS, stack);
    }

    @Override
    public void inventoryTick(@NotNull final ItemStack stack, @NotNull final Level world, @NotNull final Entity entity, final int slot, final boolean selected)
    {
        if (entity instanceof ServerPlayer player && player.tickCount % SYNC_INTERVAL == 0 && player.getMainHandItem() == stack)
        {
            RoadMarkEditor.sendMarks(player);
        }
    }

    @NotNull
    @Override
    public List<OverlayBox> getOverlayBoxes(@NotNull final Level world, @NotNull final Player player, @NotNull final ItemStack stack)
    {
        final List<OverlayBox> boxes = new ArrayList<>();
        for (final RoadMarks.MarkedPos mark : ClientRoadMarks.get(world.dimension()))
        {
            final int color = switch (mark.type())
            {
                case ROAD -> GREEN_OVERLAY;
                case CURB -> ORANGE_OVERLAY;
                case UNMARKED -> GREY_OVERLAY;
            };
            boxes.add(new OverlayBox(mark.pos(), color, 0.02f, true));
        }

        final PosSelection selection = PosSelection.readFromItemStack(stack);
        selection.startPos().ifPresent(pos -> boxes.add(new OverlayBox(pos, WHITE_OVERLAY, 0.04f, true)));
        selection.endPos().ifPresent(pos -> boxes.add(new OverlayBox(pos, WHITE_OVERLAY, 0.04f, true)));
        return boxes;
    }

    @Override
    public void appendHoverText(@NotNull final ItemStack stack, @Nullable final TooltipContext ctx, @NotNull final List<Component> tooltip, @NotNull final TooltipFlag flags)
    {
        final RoadScepterMode mode = RoadScepterMode.readFromItemStack(stack);
        tooltip.add(Component.translatable(TOOL_ROAD_SCEPTER_MODE, getMarkName(mode).withStyle(ChatFormatting.YELLOW)));
        tooltip.add(Component.translatable(TOOL_ROAD_SCEPTER_SELECTION, getSelectionName(mode).withStyle(ChatFormatting.YELLOW)));
        tooltip.add(Component.translatable(mode.area() ? TOOL_ROAD_SCEPTER_CONTROLS_AREA : TOOL_ROAD_SCEPTER_CONTROLS_SINGLE).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable(TOOL_ROAD_SCEPTER_CONTROLS_AIR).withStyle(ChatFormatting.GRAY));

        super.appendHoverText(stack, ctx, tooltip, flags);
    }

    private static MutableComponent getMarkName(final RoadScepterMode mode)
    {
        return Component.translatable(switch (mode.mark())
        {
            case ROAD -> TOOL_ROAD_SCEPTER_MODE_ROAD;
            case CURB -> TOOL_ROAD_SCEPTER_MODE_CURB;
            case UNMARKED -> TOOL_ROAD_SCEPTER_MODE_UNMARKED;
        });
    }

    private static MutableComponent getSelectionName(final RoadScepterMode mode)
    {
        return Component.translatable(mode.area() ? TOOL_ROAD_SCEPTER_SELECTION_AREA : TOOL_ROAD_SCEPTER_SELECTION_SINGLE);
    }
}
