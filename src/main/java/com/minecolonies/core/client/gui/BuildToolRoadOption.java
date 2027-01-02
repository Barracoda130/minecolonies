package com.minecolonies.core.client.gui;

import com.ldtteam.blockui.BOScreen;
import com.ldtteam.blockui.Loader;
import com.ldtteam.blockui.controls.CheckBox;
import com.ldtteam.blockui.views.View;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.client.gui.WindowExtendedBuildTool;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.ldtteam.structurize.storage.rendering.RenderingCache;
import com.minecolonies.api.blocks.AbstractBlockHut;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.util.constant.Constants;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.entity.pathfinding.roads.BlueprintRoads;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Checkbox within the build tool window of structurize, to choose whether the selected decoration is a road.
 */
public class BuildToolRoadOption extends View
{
    private static final ResourceLocation LAYOUT = new ResourceLocation(Constants.MOD_ID, "gui/layoutbuildtoolroad.xml");

    private static final String ID_OPTION   = "minecoloniesRoadOption";
    private static final String ID_CONTENT  = "roadContent";
    private static final String ID_CHECKBOX = "road";

    /**
     * Key structurize uses for the preview of the build tool.
     */
    private static final String PREVIEW_KEY = "blueprint";

    /**
     * What the player chose for each blueprint since joining the world, by pack and path.
     */
    private static final Map<String, Boolean> CHOICES = new HashMap<>();

    /**
     * Path and state of the blueprint last shown in the build tool, which is the one being placed after it closes.
     */
    @Nullable
    private static String  lastPath = null;
    private static boolean lastRoad = false;

    private final View     content;
    private final CheckBox checkBox;

    /**
     * The blueprint the checkbox currently shows the state of.
     */
    @Nullable
    private Blueprint shownBlueprint = null;
    private String    shownPath      = "";
    private String    shownKey       = "";

    private BuildToolRoadOption(final WindowExtendedBuildTool window)
    {
        super();
        setID(ID_OPTION);
        setSize(85, 14);
        setPosition(335, 221);
        putInside(window);
        Loader.createFromXMLFile(LAYOUT, this);

        content = findPaneOfTypeByID(ID_CONTENT, View.class);
        checkBox = findPaneOfTypeByID(ID_CHECKBOX, CheckBox.class);
        checkBox.setHandler(button -> {
            CHOICES.put(shownKey, checkBox.isChecked());
            lastRoad = checkBox.isChecked();
        });
        update();
    }

    /**
     * Adds the option if the screen is the build tool and does not have it yet.
     *
     * @param screen the opened screen.
     */
    public static void addTo(final Screen screen)
    {
        if (screen instanceof BOScreen boScreen
            && boScreen.getWindow() instanceof WindowExtendedBuildTool window
            && window.findPaneByID(ID_OPTION) == null)
        {
            new BuildToolRoadOption(window);
        }
    }

    /**
     * Gets whether the player wants a blueprint, which they just placed using the build tool, to be a road.
     *
     * @param path path of the blueprint within its style pack.
     * @return the choice, or null if it was not placed with the build tool.
     */
    @Nullable
    public static Boolean getPlacedChoice(final String path)
    {
        return lastPath != null && lastPath.equals(withoutLevel(path)) ? lastRoad : null;
    }

    /**
     * Forgets all choices.
     */
    public static void clear()
    {
        CHOICES.clear();
        lastPath = null;
    }

    @Override
    public void onUpdate()
    {
        super.onUpdate();
        update();
    }

    /**
     * Shows the option for the selected blueprint, if it can be a road.
     */
    private void update()
    {
        final Blueprint blueprint = RenderingCache.getOrCreateBlueprintPreviewData(PREVIEW_KEY).getBlueprint();
        final StructurePackMeta pack = StructurePacks.getSelectedPack();
        if (blueprint == null || pack == null || !canBeRoad(blueprint))
        {
            shownBlueprint = null;
            content.off();
            return;
        }

        if (blueprint != shownBlueprint)
        {
            shownBlueprint = blueprint;
            shownPath = pack.getSubPath(blueprint.getFilePath().resolve(blueprint.getFileName() + ".blueprint"));
            shownKey = pack.getName() + ":" + withoutLevel(shownPath);

            final Boolean choice = CHOICES.get(shownKey);
            checkBox.setChecked(choice != null ? choice : BlueprintRoads.isRoad(shownPath));
            lastPath = withoutLevel(shownPath);
            lastRoad = checkBox.isChecked();
            content.on();
        }
    }

    /**
     * Only decorations can be roads, not buildings or fields.
     */
    private static boolean canBeRoad(final Blueprint blueprint)
    {
        if (!MineColonies.getConfig().getServer().blueprintRoads.get())
        {
            return false;
        }

        final BlockState anchor = blueprint.getBlockState(blueprint.getPrimaryBlockOffset());
        return !(anchor.getBlock() instanceof AbstractBlockHut<?>) && !anchor.is(ModBlocks.blockPlantationField);
    }

    /**
     * All levels of a decoration share their choice, and always get placed as the first one.
     */
    private static String withoutLevel(final String path)
    {
        return path.replace('\\', '/').replaceAll("\\d*\\.blueprint$", "");
    }
}
