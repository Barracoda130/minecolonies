package com.minecolonies.core.client.render.worldevent;

import com.minecolonies.core.debug.pathtest.PathTest;
import com.minecolonies.core.debug.pathtest.PathTestTool;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Highlights the start and end of all path tests while holding the path test tool.
 */
public class PathTestRenderer
{
    private static final int START_COLOR      = 0xff55ff55;
    private static final int END_COLOR        = 0xffff5555;
    private static final int BACKGROUND_COLOR = 0x80000000;

    private static final float LINE_WIDTH = 0.05f;

    /**
     * Size of a font pixel in blocks, and how much it grows per block of distance to stay readable from afar.
     */
    private static final float MIN_TEXT_SCALE          = 0.05f;
    private static final float TEXT_SCALE_PER_DISTANCE = 0.006f;

    /**
     * The paths as last sent by the server, and the dimension they are in.
     */
    private static List<PathTest>     tests     = List.of();
    @Nullable
    private static ResourceKey<Level> dimension = null;

    private PathTestRenderer()
    {
        // Intentionally left empty
    }

    /**
     * Replace the known paths.
     *
     * @param newDimension the dimension they are in.
     * @param newTests     the paths.
     */
    public static void setTests(final ResourceKey<Level> newDimension, final List<PathTest> newTests)
    {
        dimension = newDimension;
        tests = List.copyOf(newTests);
    }

    /**
     * Render the starts and ends.
     *
     * @param ctx rendering context
     */
    static void render(final WorldEventContext ctx)
    {
        if (tests.isEmpty() || !ctx.clientLevel.dimension().equals(dimension) || !PathTestTool.isTool(ctx.mainHandItem))
        {
            return;
        }

        for (final PathTest test : tests)
        {
            renderMarker(ctx, test.start(), test.getLetters(), START_COLOR);
            renderMarker(ctx, test.end(), test.getLetters(), END_COLOR);
        }
    }

    private static void renderMarker(final WorldEventContext ctx, @Nullable final BlockPos pos, final String letters, final int color)
    {
        if (pos == null)
        {
            return;
        }

        ctx.pushPoseCameraToPos(pos);
        ctx.renderLineBoxWithShadow(BlockPos.ZERO, color, LINE_WIDTH);

        final float scale = Math.max(MIN_TEXT_SCALE, (float) Math.sqrt(pos.distToCenterSqr(ctx.cameraPosition)) * TEXT_SCALE_PER_DISTANCE);
        ctx.poseStack.translate(0.5f, 1.2f, 0.5f);
        ctx.poseStack.mulPose(ctx.mc.getEntityRenderDispatcher().cameraOrientation());
        ctx.poseStack.scale(scale, -scale, scale);
        // The background can end up in front of the letters when both are drawn at once, so draw the letters again on top
        drawLetters(ctx, letters, color, BACKGROUND_COLOR);
        drawLetters(ctx, letters, color, 0);
        ctx.popPose();
    }

    private static void drawLetters(final WorldEventContext ctx, final String letters, final int color, final int backgroundColor)
    {
        final Font font = ctx.mc.font;
        font.drawInBatch(letters,
          -font.width(letters) / 2f,
          -font.lineHeight,
          color,
          false,
          ctx.poseStack.last().pose(),
          ctx.bufferSource,
          Font.DisplayMode.SEE_THROUGH,
          backgroundColor,
          LightTexture.FULL_BRIGHT);
        ctx.bufferSource.endLastBatch();
    }
}
