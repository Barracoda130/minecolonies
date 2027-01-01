package com.minecolonies.core.entity.pathfinding;

import java.util.HashSet;
import java.util.Set;

import net.minecraft.world.level.block.state.BlockState;

/**
 * Configuration values for pathing, used by pathjobs and normally set through the navigator
 */
public class PathingOptions
{
    // x2: Weak dislike, x3: clear dislike, x4 strong dislike x5 very strong dislike

    /**
     * Maximum cost used
     */
    public static final int MAX_COST = 25;

    /**
     * Additional cost of jumping
     */
    public double jumpCost = 2D;

    /**
     * Additional cost of dropping
     */
    public double dropCost = 1D;

    /**
     * Additional cost for each point of fall damage taken by dropping
     */
    public double dropDamageCost = 0D;

    /**
     * Maximum amount of blocks to drop down
     */
    public int maxDropHeight = 9;

    /**
     * Cost improvement of paths - base 1.
     */
    public double onPathCost = 1 / 6d;

    /**
     * How strongly to keep right of the middle of marked roads, as a factor of the path cost added at their edges. 0 disables it.
     */
    public double roadCentreCost = 0D;

    /**
     * Cost improvement of paths - base 1.
     */
    public double onRailCost = 1 / 10D;

    /**
     * The rails exit cost.
     */
    public double railsExitCost = 4;

    /**
     * Additional cost of a powered rail without power, those slow down minecarts.
     * Only a moderate penalty, as rails may get powered by a passing minecart.
     */
    public double unpoweredRailCost = 5;

    /**
     * Additional cost of swimming - base 1.
     */
    public double swimCost = 4D;

    /**
     * Additional cost of cave air.
     */
    public double caveAirCost = 3D;

    /**
     * Additional cost enter entering water
     */
    public double swimCostEnter = 24D;

    /**
     * Cost to traverse trap doors
     */
    public double traverseToggleAbleCost = 3D;

    /**
     * Cost to climb a non ladder.
     */
    public double nonLadderClimbableCost = 3D;

    /**
     * Cost for walking within shapes(e.g. panels)
     */
    public double walkInShapesCost = 1D;

    /**
     * Cost to dive (head underwater).
     */
    public double divingCost = 4D;

    /**
     * Whether to keep searching for a cheaper path, like one using roads, even if the entity is used to expensive paths.
     */
    public boolean searchHarderForRoads = false;

    /**
     * Cost added for going against the blocks inherent direction/facing value
     */
    public double badDirectionCost = 5;

    /**
     * Additional cost of dropping onto farmland or jumping up from it, as both may trample it.
     */
    public double farmlandCost = 0D;

    /**
     * Additional cost of walking on top of leaves.
     */
    public double leavesCost = 0D;

    /**
     * Whether the real standing height on bottom slabs is used for jumping and dropping costs, instead of counting them as full blocks.
     */
    public boolean useSlabHeight = false;

    /**
     * Factor multiplied to the small random base cost of values, increases this increases the paths randomness/volatilty. Set to 0 to disable rng.
     */
    public double randomnessFactor = 0.1;

    /**
     * Whether to use minecart rail pathing
     */
    private boolean canUseRails        = false;
    /**
     * Can swim
     */
    private boolean canSwim          = false;
    /**
     * Allowed to enter doors (includes gates).
     */
    private boolean enterDoors       = false;

    /**
     * Allowed to enter gates?
     */
    private boolean enterGates       = true;

    /**
     * Allowed to open doors?
     */
    private boolean canOpenDoors     = false;
    /**
     * Whether to path through vines.
     */
    private boolean canClimbAdvanced = false;

    /**
     * Whether to path through dangerous blocks.
     */
    private DangerMode dangerMode = DangerMode.DEFAULT;

    /**
     * What blocks are considered dangerous, when the danger mode is 'NUANCE'
     */
    private final Set<BlockState> dangerousBlocks = new HashSet<>();

    /**
     * DEFAULT - standard blocks are treated as dangerous and avoided.
     * LAVA_ONLY - only lava blocks are treated as dangerous (compatible with previous "canPassDanger = true")
     * NONE - all blocks are considered safe.
     * NUANCE - a set of dangerous blocks should be provided to the pathing options and used to determine danger.
     * DangerMode
     */
    public enum DangerMode
    {
        DEFAULT,
        LAVA_ONLY,
        NONE,
        NUANCE;
    }

    /**
     * Whether the entity can walk underwater.
     */
    private boolean walkUnderWater = false;

    /**
     * Whether we can drop down more than one block
     */
    public boolean canDrop = true;

    /**
     * Any turn penalty to be applied for cornering, u-turns, etc.
     */    
    protected float turnPenalty = 0.0f;

    public PathingOptions()
    {}

    public boolean canOpenDoors()
    {
        return canOpenDoors;
    }

    public void setCanOpenDoors(final boolean canOpenDoors)
    {
        this.canOpenDoors = canOpenDoors;
    }

    public boolean canUseRails()
    {
        return canUseRails;
    }

    public boolean canClimbAdvanced()
    {
        return canClimbAdvanced;
    }

    public void setCanUseRails(final boolean canUseRails)
    {
        this.canUseRails = canUseRails;
    }

    public void setCanClimbAdvanced(final boolean canClimbAdvanced)
    {
        this.canClimbAdvanced = canClimbAdvanced;
    }

    public boolean canSwim()
    {
        return canSwim;
    }

    public void setCanSwim(final boolean canSwim)
    {
        this.canSwim = canSwim;
    }

    /**
     * Whether the entity can enter doors, including gates.
     * 
     * @return true if the entity can enter doors, false otherwise
     */
    public boolean canEnterDoors()
    {
        return enterDoors;
    }

    /**
     * Whether the entity can enter gates (not counting doors)
     * @return true if the entity can enter gates, false otherwise
     */
    public boolean canEnterGates()
    {
        return enterGates;
    }

    /**
     * Returns the turn penalty for the entity. This is a float value that represents the extra cost for the entity to make a turn while pathfinding.
     * A higher value increases the cost, while a lower value decreases it. A value of 0 disables the turn penalty.
     * @return the turn penalty for the entity
     */
    public float getTurnPenalty()
    {
        return turnPenalty;
    }

    public void setEnterDoors(final boolean enterDoors)
    {
        this.enterDoors = enterDoors;
    }

    public void setEnterGates(final boolean enterGates)
    {
        this.enterGates = enterGates;
    }

    public void setDangerMode(final DangerMode dangerMode)
    {
        this.dangerMode = dangerMode;
    }

    /**
     * For 'NUANCE' danger mode, indicate what blocks are considered dangerous.
     * @param specifyDangerousBlocks Set of dangerous blocks.
     */
    public void setDangerousBlocks(final Set<BlockState> specifyDangerousBlocks)
    {
        this.dangerousBlocks.clear();

        if (specifyDangerousBlocks != null)
        {
            this.dangerousBlocks.addAll(specifyDangerousBlocks);
        }
    }

    /**
     * Is this the current danger mode?
     * @param dangerMode Danger mode to test against.
     * @return
     */
    public boolean isDangerMode(final DangerMode dangerMode)
    {
        return (this.dangerMode.equals(dangerMode));
    }

    /**
     * Is the block in question dangerous given these path options?
     * @param block 
     * @return
     */
    public boolean isDangerousToPath(final BlockState block)
    {
        if (dangerMode == DangerMode.NONE) return false;

        if (dangerMode == DangerMode.LAVA_ONLY) return PathfindingUtils.isLava(block);

        if (dangerMode == DangerMode.DEFAULT) return PathfindingUtils.isDangerous(block);

        return dangerousBlocks.contains(block);
    }

    /**
     * Establish what danger mode is used.
     * @param mode Mode for treating dangerous blocks
     * @param specifyDangerousBlocks Where mode is 'NUANCE', specify blocks that constitute danger.
     * @return this
     */
    public PathingOptions withDangerMode(
        final DangerMode mode, Set<BlockState> specifyDangerousBlocks)
    {
        this.dangerMode = mode;
        setDangerousBlocks(specifyDangerousBlocks);

        return this;
    }

    public boolean canWalkUnderWater()
    {
        return walkUnderWater;
    }

    public void setWalkUnderWater(final boolean walkUnderWater)
    {
        this.walkUnderWater = walkUnderWater;
    }

    /**
     * Sets the turn penalty for the entity. 
     * @param turnPenalty the turn penalty for the entity
     */
    public void setTurnPenalty(final float turnPenalty)
    {
        this.turnPenalty = turnPenalty;
    }

    public PathingOptions withStartSwimCost(final double startSwimCost)
    {
        swimCostEnter = startSwimCost;
        return this;
    }

    public PathingOptions withSwimCost(final double swimCost)
    {
        this.swimCost = swimCost;
        return this;
    }

    public PathingOptions withJumpCost(final double jumpCost)
    {
        this.jumpCost = jumpCost;
        return this;
    }

    public PathingOptions withDropCost(final double dropCost)
    {
        this.dropCost = dropCost;
        return this;
    }

    /**
     * Limits dropping down
     *
     * @param maxDropHeight  maximum amount of blocks to drop down
     * @param dropDamageCost additional cost for each point of fall damage taken
     * @return this
     */
    public PathingOptions withDropLimit(final int maxDropHeight, final double dropDamageCost)
    {
        this.maxDropHeight = maxDropHeight;
        this.dropDamageCost = dropDamageCost;
        return this;
    }

    public PathingOptions withOnPathCost(final double onPathCost)
    {
        this.onPathCost = onPathCost;
        return this;
    }

    public PathingOptions withOnRailCost(final double onRailCost)
    {
        this.onRailCost = onRailCost;
        return this;
    }

    public PathingOptions withRailExitCost(final double railExitCost)
    {
        railsExitCost = railExitCost;
        return this;
    }

    public PathingOptions withToggleCost(final double toggleCost)
    {
        traverseToggleAbleCost = toggleCost;
        return this;
    }

    public PathingOptions withNonLadderClimbableCost(final double nonLadderClimbableCost)
    {
        this.nonLadderClimbableCost = nonLadderClimbableCost;
        return this;
    }

    public PathingOptions withDivingCost(final double divingCost)
    {
        this.divingCost = divingCost;
        return this;
    }

    public PathingOptions withBadDirectionCost(final double badDirectionCost)
    {
        this.badDirectionCost = badDirectionCost;
        return this;
    }

    /**
     * Sets the costs depending on the terrain which is walked on
     *
     * @param farmlandCost  additional cost of dropping onto farmland or jumping up from it
     * @param leavesCost    additional cost of walking on top of leaves
     * @param useSlabHeight whether to use the real standing height on bottom slabs
     * @return this
     */
    public PathingOptions withTerrainCosts(final double farmlandCost, final double leavesCost, final boolean useSlabHeight)
    {
        this.farmlandCost = farmlandCost;
        this.leavesCost = leavesCost;
        this.useSlabHeight = useSlabHeight;
        return this;
    }

    /**
     * Sets swimming ability
     *
     * @param canswim whether swimming is allowed
     * @return
     */
    public PathingOptions withCanSwim(final boolean canswim)
    {
        setCanSwim(canswim);
        return this;
    }

    /**
     * Set door opening capability
     * @param canEnter whether we can enter doors
     * @return
     */
    public PathingOptions withCanEnterDoors(final boolean canEnter)
    {
        setEnterDoors(canEnter);
        return this;
    }

    /**
     * @param canEnter whether we can enter gates
     * @return
     */
    public PathingOptions withCanEnterGates(final boolean canEnter)
    {
        setEnterGates(canEnter);
        return this;
    }

    /**
     * Set under water walking opening capability
     * @param walkUnderWater whether we can walk underwater
     * @return
     */
    public PathingOptions withWalkUnderWater(final boolean walkUnderWater)
    {
        setWalkUnderWater(walkUnderWater);
        return this;
    }

    /**
     * Set the penalty for making a turn while pathfinding.
     * 
     * @param turnPenalty the penalty for making a turn
     * @return this PathingOptions object
     */
    public PathingOptions withTurnPenalty(final float turnPenalty)
    {
        this.turnPenalty = turnPenalty;
        return this;
    }

    /**
     * Imports all options from the given other pathing options
     * @param pathingOptions
     */
    public void importFrom(final PathingOptions pathingOptions)
    {
        jumpCost = pathingOptions.jumpCost;
        dropCost = pathingOptions.dropCost;
        dropDamageCost = pathingOptions.dropDamageCost;
        maxDropHeight = pathingOptions.maxDropHeight;
        onPathCost = pathingOptions.onPathCost;
        onRailCost = pathingOptions.onRailCost;
        railsExitCost = pathingOptions.railsExitCost;
        unpoweredRailCost = pathingOptions.unpoweredRailCost;
        swimCost = pathingOptions.swimCost;
        caveAirCost = pathingOptions.caveAirCost;
        swimCostEnter = pathingOptions.swimCostEnter;
        traverseToggleAbleCost = pathingOptions.traverseToggleAbleCost;
        nonLadderClimbableCost = pathingOptions.nonLadderClimbableCost;
        divingCost = pathingOptions.divingCost;
        farmlandCost = pathingOptions.farmlandCost;
        leavesCost = pathingOptions.leavesCost;
        useSlabHeight = pathingOptions.useSlabHeight;
        searchHarderForRoads = pathingOptions.searchHarderForRoads;

        canUseRails = pathingOptions.canUseRails;
        canSwim = pathingOptions.canSwim;
        enterDoors = pathingOptions.enterDoors;
        enterGates = pathingOptions.enterGates;
        canOpenDoors = pathingOptions.canOpenDoors;
        canClimbAdvanced = pathingOptions.canClimbAdvanced;
        dangerMode = pathingOptions.dangerMode;
        dangerousBlocks.clear();
        dangerousBlocks.addAll(pathingOptions.dangerousBlocks);
        randomnessFactor = pathingOptions.randomnessFactor;
        walkUnderWater = pathingOptions.walkUnderWater;
        canDrop = pathingOptions.canDrop;
        turnPenalty = pathingOptions.turnPenalty;
        roadCentreCost = pathingOptions.roadCentreCost;
    }
}
