package com.minecolonies.core.debug.pathtest;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.ModEntities;
import com.minecolonies.api.entity.other.MinecoloniesMinecart;
import com.minecolonies.api.research.IResearchEffectManager;
import com.minecolonies.api.util.BlockPosUtil;
import com.minecolonies.core.entity.ai.minimal.EntityAIFloat;
import com.minecolonies.core.entity.ai.minimal.EntityAIInteractToggleAble;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.citizen.citizenhandlers.CitizenColonyHandler;
import com.minecolonies.core.entity.pathfinding.navigation.EntityNavigationUtils;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import com.minecolonies.core.entity.pathfinding.pathresults.PathResult;
import com.minecolonies.core.entity.pathfinding.roads.RoadClassifier;
import com.minecolonies.core.entity.pathfinding.roads.RoadLanes;
import com.minecolonies.core.entity.pathfinding.roads.RoadMarkType;
import com.minecolonies.core.entity.pathfinding.roads.RoadMarks;
import com.minecolonies.core.util.AttributeModifierUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import static com.minecolonies.api.research.util.ResearchConstants.RAILS;
import static com.minecolonies.api.research.util.ResearchConstants.VINES;
import static com.minecolonies.api.research.util.ResearchConstants.WALKING;
import static com.minecolonies.api.util.constant.CitizenConstants.RESEARCH_BONUS_MULTIPLIER;
import static com.minecolonies.core.entity.ai.minimal.EntityAIInteractToggleAble.*;

/**
 * A citizen without a colony, which only walks from the start to the end of a path test and measures how that went.
 * Only exists on the server, clients see it as a normal citizen. It is never saved.
 */
public class PathTestCitizen extends EntityCitizen
{
    /**
     * Not a real colony, but not 0 either, as citizens with that id are removed.
     */
    private static final int NO_COLONY = -1;

    /**
     * Ticks between checking whether to walk on, same as for the AI of other citizens.
     */
    private static final int WALK_INTERVAL = 5;

    /**
     * Distance to the end at which it counts as reached.
     */
    private static final int REACHED_DIST = 2;

    /**
     * Blocks moved sideways or up in one tick, which is only possible by teleporting.
     */
    private static final double TELEPORT_DIST = 1.5;

    /**
     * Blocks moved in one tick below which a citizen counts as standing.
     */
    private static final double STANDING_DIST = 0.01;

    /**
     * Citizens are told apart by their id, so it has to be unique.
     */
    private static int nextId = 1;

    private final PathTest test;
    private final BlockPos destination;

    /**
     * How it ended, null while still walking.
     */
    @Nullable
    private Result result = null;

    /**
     * Position in the previous tick.
     */
    private Vec3 lastPos;

    /**
     * The last path search which was counted.
     */
    private PathResult<?> countedSearch = null;

    private int    ticks             = 0;
    private int    standingTicks     = 0;
    private double walkedDistance    = 0;
    private double roadDistance      = 0;
    private double railDistance      = 0;
    private double laneDistance      = 0;
    private double centreSum         = 0;
    private double rightSum          = 0;
    private int    searches          = 0;
    private int    failedSearches    = 0;
    private int    searchedNodes     = 0;
    private int    highestStuckLevel = 0;
    private int    teleports         = 0;
    private float  damage            = 0;

    /**
     * How a citizen ended its walk.
     */
    public enum Result
    {
        ARRIVED,
        /**
         * Reached the end, but was teleported on the way for being stuck.
         */
        ARRIVED_TELEPORTED,
        TIMEOUT,
        DIED,
        UNLOADED,
        STOPPED
    }

    /**
     * Create a citizen at the start of a path, which has yet to be added to the world.
     *
     * @param level the world.
     * @param test  the path, which has to be complete.
     */
    public PathTestCitizen(@NotNull final ServerLevel level, @NotNull final PathTest test)
    {
        super(ModEntities.CITIZEN, level);
        this.test = test;
        destination = BlockPos.containing(getStandingPos(level, test.end()));

        final Vec3 startPos = getStandingPos(level, test.start());
        lastPos = startPos;
        moveTo(startPos.x, startPos.y, startPos.z, getRandom().nextFloat() * 360, 0);

        setCitizenColonyHandler(new NoColonyHandler(this));
        getCitizenColonyHandler().setColonyId(NO_COLONY);
        setCitizenId(nextId++);
        getEntityData().set(DATA_COLONY_ID, NO_COLONY);
        getEntityData().set(DATA_CITIZEN_ID, getCivilianID());
        setFemale(getRandom().nextBoolean());
        getEntityData().set(DATA_IS_FEMALE, isFemale() ? 1 : 0);
        setTextureId(getRandom().nextInt(255));

        goalSelector.addGoal(0, new EntityAIFloat(this));
        goalSelector.addGoal(0, new EntityAIInteractToggleAble(this, FENCE_TOGGLE, TRAP_TOGGLE, DOOR_TOGGLE));
        applyResearch(level);
    }

    /**
     * Get the position to stand at when a block was clicked: on top of it.
     */
    private static Vec3 getStandingPos(final ServerLevel level, final BlockPos pos)
    {
        final VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        return Vec3.atBottomCenterOf(pos).add(0, shape.isEmpty() ? 0 : shape.max(Direction.Axis.Y), 0);
    }

    /**
     * Within a colony, move like its own citizens do.
     */
    private void applyResearch(final ServerLevel level)
    {
        final IColony colony = IColonyManager.getInstance().getColonyByPosFromWorld(level, test.start());
        if (colony != null)
        {
            final IResearchEffectManager effects = colony.getResearchManager().getResearchEffects();
            getNavigation().getPathingOptions().setCanUseRails(effects.getEffectStrength(RAILS) > 0);
            getNavigation().getPathingOptions().setCanClimbAdvanced(effects.getEffectStrength(VINES) > 0);
            AttributeModifierUtils.addModifier(this,
              new AttributeModifier(RESEARCH_BONUS_MULTIPLIER, effects.getEffectStrength(WALKING), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
              Attributes.MOVEMENT_SPEED);
        }
    }

    /**
     * Measures the last tick and walks on. Called each tick while the test runs.
     *
     * @param maxTicks ticks after which to give up.
     */
    void update(final int maxTicks)
    {
        if (result != null)
        {
            return;
        }

        if (isRemoved())
        {
            result = Result.UNLOADED;
            return;
        }

        ticks++;
        measureMovement();
        measurePathing();

        if (ticks % WALK_INTERVAL == 0 && EntityNavigationUtils.walkToPos(this, destination, REACHED_DIST, true))
        {
            finish(teleports == 0 ? Result.ARRIVED : Result.ARRIVED_TELEPORTED);
        }
        else if (ticks >= maxTicks)
        {
            finish(Result.TIMEOUT);
        }
    }

    private void measureMovement()
    {
        final Vec3 moved = position().subtract(lastPos);
        lastPos = position();

        final double distance = moved.horizontalDistance();
        if (distance > TELEPORT_DIST || moved.y > TELEPORT_DIST)
        {
            teleports++;
            return;
        }

        if (moved.length() < STANDING_DIST)
        {
            standingTicks++;
            return;
        }

        if (isPassenger())
        {
            railDistance += distance;
            return;
        }

        walkedDistance += distance;
        final BlockPos ground = BlockPos.containing(getX(), getY() - 0.2, getZ());
        if (RoadMarks.isRoad(RoadMarks.get(level()), ground.getX(), ground.getY(), ground.getZ(), level().getBlockState(ground).getBlock()))
        {
            roadDistance += distance;
        }
        measureLane(ground, moved, distance);
    }

    /**
     * Measures how far from the middle of a marked road the last tick was walked, if along one with a lane.
     */
    private void measureLane(final BlockPos ground, final Vec3 moved, final double distance)
    {
        final RoadMarks marks = RoadMarks.get(level());
        if (marks == null)
        {
            return;
        }

        BlockPos pos = ground;
        final BlockState state = level().getBlockState(pos);
        RoadMarkType mark = marks.getMark(pos.getX(), pos.getY(), pos.getZ(), state.getBlock());
        if (mark == null && !state.isAir())
        {
            // The road may be below a thin cover, like a carpet
            final VoxelShape shape = state.getCollisionShape(level(), pos);
            if (!shape.isEmpty() && shape.max(Direction.Axis.Y) < RoadClassifier.MIN_SURFACE_HEIGHT)
            {
                pos = pos.below();
                mark = marks.getMark(pos.getX(), pos.getY(), pos.getZ(), level().getBlockState(pos).getBlock());
            }
        }

        if (mark != RoadMarkType.ROAD)
        {
            return;
        }

        // A single tick moves less than a block, so only its main direction is used as the step
        final boolean alongX = Math.abs(moved.x) > Math.abs(moved.z);
        final int dX = alongX ? (int) Math.signum(moved.x) : 0;
        final int dZ = alongX ? 0 : (int) Math.signum(moved.z);
        final int lane = marks.getLane(pos.getX(), pos.getY(), pos.getZ());
        if (RoadLanes.getWidth(lane, dX, dZ) == 0)
        {
            return;
        }

        final double offset = RoadLanes.getOffset(lane, dX, dZ);
        laneDistance += distance;
        centreSum += Math.abs(offset) * distance;
        rightSum += offset * distance;
    }

    private void measurePathing()
    {
        final MinecoloniesAdvancedPathNavigate navigator = (MinecoloniesAdvancedPathNavigate) getNavigation();
        highestStuckLevel = Math.max(highestStuckLevel, navigator.getStuckHandler().getStuckLevel());

        final PathResult<?> search = navigator.getPathResult();
        if (search != null && search != countedSearch && search.hasPath())
        {
            countedSearch = search;
            searches++;
            searchedNodes += search.searchedNodes;
            if (search.failedToReachDestination())
            {
                failedSearches++;
            }
        }
    }

    /**
     * Ends the walk and removes the citizen.
     *
     * @param reason how it ended.
     */
    void finish(final Result reason)
    {
        if (result != null)
        {
            return;
        }

        result = reason;
        final Entity vehicle = getVehicle();
        getNavigation().stop();
        stopRiding();
        if (vehicle instanceof MinecoloniesMinecart)
        {
            vehicle.discard();
        }
        discard();
    }

    @Override
    public boolean hurt(@NotNull final DamageSource source, final float amount)
    {
        // Players and monsters must not influence the test
        if (source.getEntity() != null)
        {
            return false;
        }

        final float before = getHealth();
        final boolean hurt = super.hurt(source, amount);
        damage += Math.max(0, before - getHealth());
        return hurt;
    }

    @Override
    public void die(@NotNull final DamageSource source)
    {
        finish(Result.DIED);
    }

    @Override
    public boolean canBeSeenAsEnemy()
    {
        return false;
    }

    @NotNull
    @Override
    public InteractionResult checkAndHandleImportantInteractions(final Player player, @NotNull final InteractionHand hand)
    {
        return InteractionResult.PASS;
    }

    @NotNull
    @Override
    public InteractionResult interactAt(final Player player, final Vec3 vec, final InteractionHand hand)
    {
        return InteractionResult.PASS;
    }

    @Override
    public boolean shouldBeSaved()
    {
        return false;
    }

    public PathTest getTest()
    {
        return test;
    }

    @Nullable
    public Result getResult()
    {
        return result;
    }

    public int getTicks()
    {
        return ticks;
    }

    public int getStandingTicks()
    {
        return standingTicks;
    }

    /**
     * @return the distance from start to end as the crow flies.
     */
    public double getStraightDistance()
    {
        return Math.sqrt(test.start().distSqr(test.end()));
    }

    /**
     * @return how far from the end the citizen was last.
     */
    public double getRemainingDistance()
    {
        return BlockPosUtil.dist(BlockPos.containing(lastPos), destination);
    }

    public double getWalkedDistance()
    {
        return walkedDistance;
    }

    public double getRoadDistance()
    {
        return roadDistance;
    }

    public double getRailDistance()
    {
        return railDistance;
    }

    /**
     * @return the distance walked along roads with a lane, which is what the sums below are over.
     */
    public double getLaneDistance()
    {
        return laneDistance;
    }

    /**
     * @return the sum of the distances from the middle of the road, weighted by the distance walked.
     */
    public double getCentreSum()
    {
        return centreSum;
    }

    /**
     * @return like {@link #getCentreSum()}, but negative when left of the middle.
     */
    public double getRightSum()
    {
        return rightSum;
    }

    public int getSearches()
    {
        return searches;
    }

    public int getFailedSearches()
    {
        return failedSearches;
    }

    public int getSearchedNodes()
    {
        return searchedNodes;
    }

    public int getHighestStuckLevel()
    {
        return highestStuckLevel;
    }

    public int getTeleports()
    {
        return teleports;
    }

    public float getDamage()
    {
        return damage;
    }

    /**
     * Keeps the citizen from looking for its colony, and being removed for not having one.
     */
    private static class NoColonyHandler extends CitizenColonyHandler
    {
        private NoColonyHandler(final PathTestCitizen citizen)
        {
            super(citizen);
        }

        @Override
        public void registerWithColony(final int colonyID, final int citizenID)
        {
            // Intentionally left empty
        }

        @Nullable
        @Override
        public IColony getColonyOrRegister()
        {
            return null;
        }
    }
}
