package com.minecolonies.core.entity.pathfinding.roads;

/**
 * How a marked block is treated by pathing, regardless of its block type.
 */
public enum RoadMarkType
{
    /**
     * Preferred for walking, equal to blocks within the path block tag.
     */
    ROAD,

    /**
     * Edge of a road, can be crossed but should not be walked along.
     */
    CURB,

    /**
     * Explicitly not marked by a player, the block type decides as usual. Saved, so that automatic marking does not mark it again.
     */
    UNMARKED
}
