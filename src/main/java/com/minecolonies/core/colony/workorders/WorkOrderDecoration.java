package com.minecolonies.core.colony.workorders;

import com.ldtteam.structurize.api.RotationMirror;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.IWorkManager;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.util.MessageUtils;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.entity.ai.workers.util.ConstructionTapeHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import static com.minecolonies.api.util.constant.Suppression.UNUSED_METHOD_PARAMETERS_SHOULD_BE_REMOVED;
import static com.minecolonies.api.util.constant.TranslationConstants.MESSAGE_NEW_DECORATION_REQUEST;

/**
 * A work order that the build can take to build decorations.
 */
public class WorkOrderDecoration extends AbstractWorkOrder
{
    private static final String TAG_ROAD = "road";

    /**
     * Whether the player chose it to be a road, or null if they did not choose.
     */
    @Nullable
    private Boolean road = null;

    public static WorkOrderDecoration create(
      @NotNull final WorkOrderType type,
      final String packName,
      final String path,
      final String translationKey,
      final BlockPos location,
      final RotationMirror rotMir,
      final int currentLevel)
    {
        int targetLevel = currentLevel;
        switch (type)
        {
            case BUILD:
                targetLevel = 1;
                break;
            case UPGRADE:
                targetLevel++;
                break;
            case REMOVE:
                targetLevel = 0;
                break;
        }

        return new WorkOrderDecoration(
          packName,
          path,
          translationKey,
          type,
          location,
          rotMir,
          currentLevel,
          targetLevel);
    }

    /**
     * Unused constructor for reflection.
     */
    public WorkOrderDecoration()
    {
        super();
    }

    private WorkOrderDecoration(
      String packName, String path, final String translationKey, WorkOrderType workOrderType, BlockPos location, RotationMirror rotMir, int currentLevel,
      int targetLevel)
    {
        super(packName, path, translationKey, workOrderType, location, rotMir, currentLevel, targetLevel);
    }

    /**
     * Checks if a builder may accept this workOrder.
     *
     * @param building which could build it or not
     * @return true if he is able to.
     */
    @SuppressWarnings(UNUSED_METHOD_PARAMETERS_SHOULD_BE_REMOVED)
    public boolean canBuild(final IBuilding building)
    {
        return building instanceof BuildingBuilder && building.getBuildingLevel() > 0;
    }

    /**
     * Checks if a builder may accept this workOrder while ignoring the distance to the builder.
     * <p>
     * @param position position of the builders own hut.
     * @param level    level of the builders hut.
     * @return true if so.
     */
    @SuppressWarnings(UNUSED_METHOD_PARAMETERS_SHOULD_BE_REMOVED)
    public boolean canBuildIgnoringDistance(@NotNull IBuilding building, final BlockPos position, final int level)
    {
        return level > 0;
    }

    /**
     * Get whether the player chose this to be a road.
     *
     * @return the choice, or null if they did not choose.
     */
    @Nullable
    public Boolean getRoad()
    {
        return road;
    }

    /**
     * Set whether this is a road.
     *
     * @param road the choice, or null for none.
     */
    public void setRoad(@Nullable final Boolean road)
    {
        this.road = road;
    }

    @Override
    public void read(@NotNull final CompoundTag compound, final IWorkManager manager)
    {
        super.read(compound, manager);
        road = compound.contains(TAG_ROAD) ? compound.getBoolean(TAG_ROAD) : null;
    }

    @Override
    public void write(@NotNull final CompoundTag compound)
    {
        super.write(compound);
        if (road != null)
        {
            compound.putBoolean(TAG_ROAD, road);
        }
    }

    @Override
    public boolean isValid(final IColony colony)
    {
        return super.isValid(colony) && this.getStructurePath() != null && !this.getStructurePath().isEmpty();
    }

    @Override
    public void onAdded(final IColony colony, final boolean readingFromNbt)
    {
        super.onAdded(colony, readingFromNbt);
        if (!readingFromNbt && colony != null && colony.getWorld() != null)
        {
            ConstructionTapeHelper.placeConstructionTape(this, colony.getWorld(), colony);
            MessageUtils.format(MESSAGE_NEW_DECORATION_REQUEST, colony.getName()).sendTo(colony).forManagers();
        }
    }

    @Override
    public void onRemoved(final IColony colony)
    {
        super.onRemoved(colony);
        ConstructionTapeHelper.removeConstructionTape(this, colony.getWorld());
    }
}
