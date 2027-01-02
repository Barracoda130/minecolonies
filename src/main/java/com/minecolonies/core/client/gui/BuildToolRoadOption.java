package com.minecolonies.core.client.gui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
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
import com.minecolonies.api.util.Log;
import com.minecolonies.api.util.constant.Constants;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.entity.pathfinding.roads.BlueprintRoads;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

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
     * File the choices of the player are saved in, for all worlds.
     */
    private static final Path CHOICES_FILE = FMLPaths.CONFIGDIR.get().resolve("minecolonies-road-choices.json");

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /**
     * What the player last chose for each blueprint, by pack and path. Null until loaded.
     */
    @Nullable
    private static Map<String, Boolean> choices = null;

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
            lastRoad = checkBox.isChecked();
            getChoices().put(shownKey, lastRoad);
            saveChoices();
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
     * Gets the saved choices, loads them if needed.
     */
    private static Map<String, Boolean> getChoices()
    {
        if (choices == null)
        {
            choices = new TreeMap<>();
            if (Files.exists(CHOICES_FILE))
            {
                try
                {
                    final Map<String, Boolean> loaded = GSON.fromJson(Files.readString(CHOICES_FILE), new TypeToken<Map<String, Boolean>>() {}.getType());
                    if (loaded != null)
                    {
                        choices.putAll(loaded);
                    }
                }
                catch (final IOException | JsonParseException ex)
                {
                    Log.getLogger().error("Unable to load the road choices", ex);
                }
            }
        }
        return choices;
    }

    private static void saveChoices()
    {
        try
        {
            Files.writeString(CHOICES_FILE, GSON.toJson(getChoices()));
        }
        catch (final IOException ex)
        {
            Log.getLogger().error("Unable to save the road choices", ex);
        }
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
            shownKey = pack.getName() + ":" + shownPath.replace('\\', '/');

            final Boolean choice = getChoices().get(shownKey);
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
     * Decorations with levels always get placed as the first one, regardless of the selected level.
     */
    private static String withoutLevel(final String path)
    {
        return path.replace('\\', '/').replaceAll("\\d*\\.blueprint$", "");
    }
}
