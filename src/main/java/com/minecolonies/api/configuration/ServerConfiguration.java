package com.minecolonies.api.configuration;

import com.ldtteam.common.config.AbstractConfiguration;
import com.minecolonies.api.colony.permissions.Explosions;
import com.minecolonies.api.util.constant.CitizenConstants;
import net.neoforged.neoforge.common.ModConfigSpec.*;

import java.util.List;
import java.util.function.Predicate;

import static com.minecolonies.api.util.constant.Constants.*;

/**
 * Mod server configuration. Loaded serverside, synced on connection.
 */
public class ServerConfiguration extends AbstractConfiguration
{
    /*  --------------------------------------------------------------------------- *
     *  ------------------- ######## Gameplay settings ######## ------------------- *
     *  --------------------------------------------------------------------------- */

    public final IntValue     initialCitizenAmount;
    public final BooleanValue allowInfiniteSupplyChests;
    public final BooleanValue allowInfiniteColonies;
    public final BooleanValue allowOtherDimColonies;
    public final IntValue     maxCitizenPerColony;
    public final BooleanValue enableInDevelopmentFeatures;
    public final BooleanValue alwaysRenderNameTag;
    public final BooleanValue workersAlwaysWorkInRain;
    public final IntValue     luckyBlockChance;
    public final IntValue     minThLevelToTeleport;
    public final DoubleValue  foodModifier;
    public final IntValue     diseaseModifier;
    public final BooleanValue forceLoadColony;
    public final IntValue     loadtime;
    public final IntValue     colonyLoadStrictness;
    public final IntValue     maxTreeSize;
    public final BooleanValue noSupplyPlacementRestrictions;
    public final BooleanValue skyRaiders;

    /*  --------------------------------------------------------------------------- *
     *  ------------------- ######## Research settings ######## ------------------- *
     *  --------------------------------------------------------------------------- */
    public final BooleanValue                        researchCreativeCompletion;
    public final BooleanValue                        researchDebugLog;
    public final ConfigValue<List<? extends String>> researchResetCost;

    /*  --------------------------------------------------------------------------- *
     *  ------------------- ######## Command settings ######## ------------------- *
     *  --------------------------------------------------------------------------- */

    public final BooleanValue canPlayerUseRTPCommand;
    public final BooleanValue canPlayerUseColonyTPCommand;
    public final BooleanValue canPlayerUseAllyTHTeleport;
    public final BooleanValue canPlayerUseHomeTPCommand;
    public final BooleanValue canPlayerUseShowColonyInfoCommand;
    public final BooleanValue canPlayerUseKillCitizensCommand;
    public final BooleanValue canPlayerUseModifyCitizensCommand;
    public final BooleanValue canPlayerUseAddOfficerCommand;
    public final BooleanValue canPlayerUseDeleteColonyCommand;
    public final BooleanValue canPlayerUseResetCommand;

    /*  --------------------------------------------------------------------------- *
     *  ------------------- ######## Claim settings ######## ------------------- *
     *  --------------------------------------------------------------------------- */

    public final IntValue     maxColonySize;
    public final IntValue     minColonyDistance;
    public final IntValue     initialColonySize;
    public final IntValue     maxDistanceFromWorldSpawn;
    public final IntValue     minDistanceFromWorldSpawn;

    /*  ------------------------------------------------------------------------- *
     *  ------------------- ######## Combat Settings ######## ------------------- *
     *  ------------------------------------------------------------------------- */

    public final BooleanValue enableColonyRaids;
    public final IntValue     raidDifficulty;
    public final IntValue     maxRaiders;
    public final BooleanValue raidersbreakblocks;
    public final IntValue     averageNumberOfNightsBetweenRaids;
    public final IntValue     minimumNumberOfNightsBetweenRaids;
    public final BooleanValue raidersbreakdoors;
    public final BooleanValue mobAttackCitizens;
    public final DoubleValue  guardDamageMultiplier;
    public final DoubleValue  guardHealthMult;
    public final BooleanValue pvp_mode;

    /*  ----------------------------------------------------------------------------- *
     *  ------------------- ######## Permission Settings ######## ------------------- *
     *  ----------------------------------------------------------------------------- */

    public final BooleanValue          enableColonyProtection;
    public final EnumValue<Explosions> turnOffExplosionsInColonies;
    public final IntValue              permissionEventMinBypassPermLevel;

    /*  -------------------------------------------------------------------------------- *
     *  ------------------- ######## Compatibility Settings ######## ------------------- *
     *  -------------------------------------------------------------------------------- */

    public final BooleanValue                        auditCraftingTags;
    public final BooleanValue                        debugInventories;
    public final BooleanValue                        blueprintBuildMode;

    /*  ------------------------------------------------------------------------------ *
     *  ------------------- ######## Pathfinding Settings ######## ------------------- *
     *  ------------------------------------------------------------------------------ */

    public final IntValue citizenStuckSecondsPerBlock;
    public final IntValue minimumRailsToPath;
    public final DoubleValue pathNodeLimitMultiplier;
    public final IntValue citizenMaxDropHeight;
    public final BooleanValue blueprintRoads;
    public final DoubleValue curbCost;
    public final DoubleValue roadCentreCost;
    public final ConfigValue<List<? extends String>> blueprintRoadWords;
    public final ConfigValue<List<? extends String>> blueprintRoadExcludedWords;
    public final DoubleValue pathCostRoad;
    public final DoubleValue pathCostRail;
    public final DoubleValue pathCostJump;
    public final DoubleValue pathCostDrop;
    public final DoubleValue pathCostSwim;
    public final DoubleValue pathCostEnterWater;
    public final DoubleValue pathCostDive;
    public final DoubleValue pathCostDoor;
    public final DoubleValue pathCostCaveAir;
    public final BooleanValue searchHarderForRoads;

    /*  --------------------------------------------------------------------------------- *
     *  ------------------- ######## Request System Settings ######## ------------------- *
     *  --------------------------------------------------------------------------------- */

    public final BooleanValue creativeResolve;

    /**
     * Builds server configuration.
     *
     * @param builder config builder
     */
    public ServerConfiguration(final Builder builder)
    {
        super(builder, MOD_ID);
        final Predicate<Object> stringValidator = s -> s instanceof String;

        createCategory("gameplay");

        initialCitizenAmount = defineInteger("initialcitizenamount", 4, 1, 10);
        allowInfiniteSupplyChests = defineBoolean("allowinfinitesupplychests", false);
        allowInfiniteColonies = defineBoolean("allowinfinitecolonies", false);
        allowOtherDimColonies = defineBoolean("allowotherdimcolonies", true);
        maxCitizenPerColony = defineInteger("maxcitizenpercolony", 250, 25, CitizenConstants.CITIZEN_LIMIT_MAX);
        enableInDevelopmentFeatures = defineBoolean("enableindevelopmentfeatures", false);
        alwaysRenderNameTag = defineBoolean("alwaysrendernametag", true);
        workersAlwaysWorkInRain = defineBoolean("workersalwaysworkinrain", false);
        luckyBlockChance = defineInteger("luckyblockchance", 1, 0, 100);
        minThLevelToTeleport = defineInteger("minthleveltoteleport", 3, 0, 5);
        foodModifier = defineDouble("foodmodifier", 1.0, 0.1, 100);
        diseaseModifier = defineInteger("diseasemodifier", 5, 1, 100);
        forceLoadColony = defineBoolean("forceloadcolony", true);
        loadtime = defineInteger("loadtime", 20, 1, 1440);
        colonyLoadStrictness = defineInteger("colonyloadstrictness", 3, 1, 15);
        maxTreeSize = defineInteger("maxtreesize", 400, 1, 1000);
        noSupplyPlacementRestrictions = defineBoolean("nosupplyplacementrestrictions", false);
        skyRaiders = defineBoolean("skyraiders", false);

        swapToCategory("research");
        researchCreativeCompletion = defineBoolean("researchcreativecompletion", true);
        researchDebugLog = defineBoolean("researchdebuglog", false);
        researchResetCost = defineList("researchresetcost", () -> "item ID, possibly with data", stringValidator, "minecolonies:ancienttome:1");

        swapToCategory("commands");

        canPlayerUseRTPCommand = defineBoolean("canplayerusertpcommand", false);
        canPlayerUseColonyTPCommand = defineBoolean("canplayerusecolonytpcommand", false);
        canPlayerUseAllyTHTeleport = defineBoolean("canplayeruseallytownhallteleport", true);
        canPlayerUseHomeTPCommand = defineBoolean("canplayerusehometpcommand", false);
        canPlayerUseShowColonyInfoCommand = defineBoolean("canplayeruseshowcolonyinfocommand", true);
        canPlayerUseKillCitizensCommand = defineBoolean("canplayerusekillcitizenscommand", false);
        canPlayerUseModifyCitizensCommand = defineBoolean("canplayerusemodifycitizenscommand", false);
        canPlayerUseAddOfficerCommand = defineBoolean("canplayeruseaddofficercommand", true);
        canPlayerUseDeleteColonyCommand = defineBoolean("canplayerusedeletecolonycommand", false);
        canPlayerUseResetCommand = defineBoolean("canplayeruseresetcommand", false);

        swapToCategory("claims");

        maxColonySize = defineInteger("maxColonySize", 20, 1, 250);
        minColonyDistance = defineInteger("minColonyDistance", 8, 1, 200);
        initialColonySize = defineInteger("initialColonySize", 4, 1, 15);
        maxDistanceFromWorldSpawn = defineInteger("maxdistancefromworldspawn", 30000, 1000, Integer.MAX_VALUE);
        minDistanceFromWorldSpawn = defineInteger("mindistancefromworldspawn", 0, 0, 1000);

        swapToCategory("combat");

        enableColonyRaids = defineBoolean("enablecolonyraids", true);
        raidDifficulty = defineInteger("raidDifficulty", DEFAULT_BARBARIAN_DIFFICULTY, MIN_BARBARIAN_DIFFICULTY, MAX_BARBARIAN_DIFFICULTY);
        maxRaiders = defineInteger("maxRaiders", 80, MIN_BARBARIAN_HORDE_SIZE, MAX_BARBARIAN_HORDE_SIZE);
        raidersbreakblocks = defineBoolean("raidersbreakblocks", true);
        averageNumberOfNightsBetweenRaids = defineInteger("averagenumberofnightsbetweenraids", 14, 1, 50);
        minimumNumberOfNightsBetweenRaids = defineInteger("minimumnumberofnightsbetweenraids", 10, 1, 30);
        mobAttackCitizens = defineBoolean("mobattackcitizens", true);
        raidersbreakdoors = defineBoolean("raidersbreakdoors", true);
        guardDamageMultiplier = defineDouble("guardDamageMultiplier", 1.0, 0.1, 15.0);
        guardHealthMult = defineDouble("guardhealthmult", 1.0, 0.1, 5.0);
        pvp_mode = defineBoolean("pvp_mode", false);

        swapToCategory("permissions");

        enableColonyProtection = defineBoolean("enablecolonyprotection", true);
        turnOffExplosionsInColonies = defineEnum("turnoffexplosionsincolonies", Explosions.DAMAGE_ENTITIES);
        permissionEventMinBypassPermLevel = defineInteger("permissioneventbypassminpermlevel", 2, 0, 4);

        swapToCategory("compatibility");

        auditCraftingTags = defineBoolean("auditcraftingtags", false);
        debugInventories = defineBoolean("debuginventories", false);
        blueprintBuildMode = defineBoolean("blueprintbuildmode", false);

        citizenStuckSecondsPerBlock = defineInteger("citizenstucksecondsperblock", 2, 1, 60);
        pathNodeLimitMultiplier = defineDouble("pathNodeLimitMultiplier", 1, 1, 4);
        minimumRailsToPath = defineInteger("minimumrailstopath", 8, 5, 100);
        citizenMaxDropHeight = defineInteger("citizenmaxdropheight", 9, 1, 9);
        blueprintRoads = defineBoolean("blueprintroads", true);
        curbCost = defineDouble("curbcost", 2, 1, 10);
        roadCentreCost = defineDouble("roadcentrecost", 1, 0, 4);
        blueprintRoadWords = defineList("blueprintroadwords", () -> "road", stringValidator, "road", "path", "bridge", "/street/", "/streets/", "/alley/", "/alleys/", "/avenue/", "/avenues/", "/avenue_", "/avenueodd", "/boulevard/", "/boulevards/");
        blueprintRoadExcludedWords = defineList("blueprintroadexcludedwords", () -> "/rails/", stringValidator, "/rails/", "railroad", "/sewage/", "/walls/");
        pathCostRoad = defineDouble("pathCostRoad", 1 / 6d, 0.05, 1);
        pathCostRail = defineDouble("pathCostRail", 1 / 10D, 0.05, 1);
        pathCostJump = defineDouble("pathCostJump", 2, 0, 64);
        pathCostDrop = defineDouble("pathCostDrop", 1, 0, 64);
        pathCostSwim = defineDouble("pathCostSwim", 4, 0, 64);
        pathCostEnterWater = defineDouble("pathCostEnterWater", 24, 0, 64);
        pathCostDive = defineDouble("pathCostDive", 4, 0, 64);
        pathCostDoor = defineDouble("pathCostDoor", 3, 0, 64);
        pathCostCaveAir = defineDouble("pathCostCaveAir", 3, 0, 64);
        searchHarderForRoads = defineBoolean("searchharderforroads", false);

        swapToCategory("requestSystem");

        creativeResolve = defineBoolean("creativeresolve", false);

        finishCategory();
    }
}
