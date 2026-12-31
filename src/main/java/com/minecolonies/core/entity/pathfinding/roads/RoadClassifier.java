package com.minecolonies.core.entity.pathfinding.roads;

import com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock;
import com.ldtteam.domumornamentum.client.model.data.MaterialTextureData;
import com.ldtteam.structurize.blockentities.interfaces.IBlueprintDataProviderBE;
import com.ldtteam.structurize.blocks.ModBlocks;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.*;
import java.util.function.Predicate;

/**
 * Splits the walkable surface of a road blueprint into the road itself and its curbs.
 * <p>
 * The center of the blueprint is assumed to be road, everything connected to it which is made of the same materials is road as well. The remaining surface next to it is curb.
 */
public final class RoadClassifier
{
    /**
     * Min height of a collision shape to stand on, anything lower can be walked through
     */
    private static final double MIN_SURFACE_HEIGHT = 0.4;

    /**
     * Min horizontal size of a collision shape to stand on
     */
    private static final double MIN_SURFACE_WIDTH = 0.9;

    /**
     * Share of the biggest layer which a lower layer needs to have, to be considered the layer of the road
     */
    private static final double MIN_LAYER_SHARE = 0.75;

    /**
     * Share of the center which has to be walkable, to allow for a lamp post in the middle of the road
     */
    private static final double MIN_CENTER_SHARE = 0.8;

    /**
     * Max width of a curb, anything reaching further away from the road is not part of it
     */
    private static final int MAX_CURB_WIDTH = 3;

    /**
     * Largest patch of a different material which is still considered part of the road surrounding it
     */
    private static final int MAX_GAP_SIZE = 2;

    /**
     * Share of curbs without another curb of the same material close by, above which the blueprint is considered to be a mix of road materials
     */
    private static final double MAX_SCATTERED_SHARE = 0.35;

    /**
     * Texture data key of domum ornamentum blocks
     */
    private static final String TAG_TEXTURE_DATA = "textureData";

    /**
     * Key of the block which replaces a jigsaw block when placed
     */
    private static final String TAG_FINAL_STATE = "final_state";

    private final Blueprint             blueprint;
    private final Map<BlockPos, String> surface = new HashMap<>();
    private final Set<BlockPos>         road    = new HashSet<>();

    private RoadClassifier(final Blueprint blueprint)
    {
        this.blueprint = blueprint;
    }

    /**
     * Classify the surface of the given blueprint.
     *
     * @param blueprint the blueprint, in the rotation it is used in.
     * @param hasCurbs  whether to look for curbs, everything is road if not.
     * @return types by local position, positions which are neither road nor curb are not included.
     */
    public static Map<BlockPos, RoadMarkType> classify(final Blueprint blueprint, final boolean hasCurbs)
    {
        return new RoadClassifier(blueprint).classify(hasCurbs);
    }

    private Map<BlockPos, RoadMarkType> classify(final boolean hasCurbs)
    {
        findSurface();
        if (surface.isEmpty())
        {
            return Map.of();
        }

        final int layer = findRoadLayer();
        final Set<BlockPos> center = findCenter(layer);
        final Set<BlockPos> connected;
        final Set<BlockPos> curbs = new HashSet<>();

        if (center.isEmpty())
        {
            connected = surface.keySet();
        }
        else
        {
            final Set<String> materials = new HashSet<>();
            center.forEach(pos -> materials.add(surface.get(pos)));

            connected = findConnected(center, surface::containsKey);
            if (hasCurbs)
            {
                road.addAll(findConnected(center, pos -> surface.containsKey(pos) && materials.contains(surface.get(pos))));
                fillGaps(connected);
                addContinuations(connected);
            }
            else
            {
                road.addAll(connected);
            }

            curbs.addAll(connected);
            curbs.removeAll(road);
        }

        if (center.isEmpty() || !reachesEdge() || isScattered(curbs))
        {
            // Not clear what is what, do not guess
            road.addAll(connected);
            curbs.clear();
        }

        final Map<BlockPos, RoadMarkType> result = new HashMap<>();
        road.forEach(pos -> result.put(pos, RoadMarkType.ROAD));
        for (final BlockPos pos : curbs)
        {
            // Natural ground next to a road is no curb
            if (!blueprint.getBlockState(pos).is(BlockTags.DIRT) && !blueprint.getBlockState(pos).is(BlockTags.SAND))
            {
                result.put(pos, RoadMarkType.CURB);
            }
        }
        return result;
    }

    /**
     * Finds all blocks which have space to walk above.
     */
    private void findSurface()
    {
        for (int x = 0; x < blueprint.getSizeX(); x++)
        {
            for (int z = 0; z < blueprint.getSizeZ(); z++)
            {
                // Space above the blueprint is free
                int freeBlocks = 2;
                for (int y = blueprint.getSizeY() - 1; y >= 0; y--)
                {
                    final BlockPos pos = new BlockPos(x, y, z);
                    final BlockState state = blueprint.getBlockState(pos);
                    if (isPlaceholder(state) || !state.getFluidState().isEmpty())
                    {
                        // Unknown content, but usually open
                        freeBlocks++;
                        continue;
                    }

                    final VoxelShape shape = state.getCollisionShape(blueprint, pos);
                    if (shape.isEmpty() || shape.max(Direction.Axis.Y) < MIN_SURFACE_HEIGHT || state.getBlock() instanceof EntityBlock && isDataProvider(state, pos))
                    {
                        freeBlocks++;
                        continue;
                    }

                    if (freeBlocks >= 2 && isStandable(state, shape))
                    {
                        surface.put(pos, getMaterial(pos, state));
                    }
                    freeBlocks = 0;
                }
            }
        }
    }

    private static boolean isStandable(final BlockState state, final VoxelShape shape)
    {
        return !(state.getBlock() instanceof LeavesBlock)
            && shape.max(Direction.Axis.Y) <= 1.0
            && shape.max(Direction.Axis.X) - shape.min(Direction.Axis.X) >= MIN_SURFACE_WIDTH
            && shape.max(Direction.Axis.Z) - shape.min(Direction.Axis.Z) >= MIN_SURFACE_WIDTH;
    }

    private static boolean isPlaceholder(final BlockState state)
    {
        return state.is(ModBlocks.blockSubstitution.get()) || state.is(ModBlocks.blockSolidSubstitution.get()) || state.is(ModBlocks.blockFluidSubstitution.get());
    }

    /**
     * Decoration controllers and similar, which are attached on top of or next to the actual road.
     */
    private static boolean isDataProvider(final BlockState state, final BlockPos pos)
    {
        return ((EntityBlock) state.getBlock()).newBlockEntity(pos, state) instanceof IBlueprintDataProviderBE;
    }

    /**
     * Finds the layer containing the road, which is the lowest one of about the biggest size. Higher ones may be roofs.
     */
    private int findRoadLayer()
    {
        final int[] sizes = new int[blueprint.getSizeY()];
        int max = 0;
        for (final BlockPos pos : surface.keySet())
        {
            max = Math.max(max, ++sizes[pos.getY()]);
        }

        int layer = 0;
        while (sizes[layer] < max * MIN_LAYER_SHARE)
        {
            layer++;
        }
        return layer;
    }

    /**
     * Finds the middle of the road, 3 blocks for odd and 2 blocks for even sizes. If that is not walkable the closest area which is gets used.
     *
     * @return the positions, empty if there are none.
     */
    private Set<BlockPos> findCenter(final int layer)
    {
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (final BlockPos pos : surface.keySet())
        {
            if (Math.abs(pos.getY() - layer) <= 1)
            {
                minX = Math.min(minX, pos.getX());
                minZ = Math.min(minZ, pos.getZ());
                maxX = Math.max(maxX, pos.getX());
                maxZ = Math.max(maxZ, pos.getZ());
            }
        }

        final int sizeX = getCenterSize(maxX - minX + 1);
        final int sizeZ = getCenterSize(maxZ - minZ + 1);
        final int centerX = minX + (maxX - minX + 1 - sizeX) / 2;
        final int centerZ = minZ + (maxZ - minZ + 1 - sizeZ) / 2;

        Set<BlockPos> best = Set.of();
        int bestDistance = Integer.MAX_VALUE;
        long bestMaterials = Long.MAX_VALUE;
        for (int x = minX; x + sizeX - 1 <= maxX; x++)
        {
            for (int z = minZ; z + sizeZ - 1 <= maxZ; z++)
            {
                final int distance = (x - centerX) * (x - centerX) + (z - centerZ) * (z - centerZ);
                if (distance <= bestDistance)
                {
                    final Set<BlockPos> area = getArea(x, z, sizeX, sizeZ, layer);
                    final long materials = area.stream().map(surface::get).distinct().count();
                    if (!area.isEmpty() && (distance < bestDistance || materials < bestMaterials))
                    {
                        best = area;
                        bestDistance = distance;
                        bestMaterials = materials;
                    }
                }
            }
        }
        return best;
    }

    private static int getCenterSize(final int size)
    {
        return Math.min(size, size % 2 == 0 ? 2 : 3);
    }

    /**
     * Gets the surface of an area close to the given layer, empty if too much of it is not walkable.
     */
    private Set<BlockPos> getArea(final int startX, final int startZ, final int sizeX, final int sizeZ, final int layer)
    {
        final Set<BlockPos> area = new HashSet<>();
        for (int x = startX; x < startX + sizeX; x++)
        {
            for (int z = startZ; z < startZ + sizeZ; z++)
            {
                for (final int y : new int[] {layer, layer - 1, layer + 1})
                {
                    final BlockPos pos = new BlockPos(x, y, z);
                    if (surface.containsKey(pos))
                    {
                        area.add(pos);
                        break;
                    }
                }
            }
        }
        return area.size() < sizeX * sizeZ * MIN_CENTER_SHARE ? Set.of() : area;
    }

    /**
     * Finds everything which can be walked to from the given positions.
     *
     * @param start   the starting positions.
     * @param allowed the positions to walk on.
     */
    private static Set<BlockPos> findConnected(final Set<BlockPos> start, final Predicate<BlockPos> allowed)
    {
        final Set<BlockPos> found = new HashSet<>(start);
        final Deque<BlockPos> open = new ArrayDeque<>(start);
        while (!open.isEmpty())
        {
            final BlockPos current = open.poll();
            for (final Direction direction : Direction.Plane.HORIZONTAL)
            {
                for (int y = -1; y <= 1; y++)
                {
                    final BlockPos next = current.relative(direction).above(y);
                    if (allowed.test(next) && found.add(next))
                    {
                        open.add(next);
                    }
                }
            }
        }
        return found;
    }

    /**
     * Finds everything of the same material connected to the given position.
     */
    private Set<BlockPos> findPatch(final BlockPos pos)
    {
        final String material = surface.get(pos);
        return findConnected(Set.of(pos), next -> material.equals(surface.get(next)));
    }

    /**
     * Adds small patches of other materials which have road on opposite sides, e.g. lights within the road.
     */
    private void fillGaps(final Set<BlockPos> connected)
    {
        final Set<BlockPos> checked = new HashSet<>(road);
        final Set<BlockPos> gaps = new HashSet<>();
        for (final BlockPos pos : connected)
        {
            if (checked.contains(pos))
            {
                continue;
            }

            final Set<BlockPos> patch = findPatch(pos);
            checked.addAll(patch);
            if (patch.size() <= MAX_GAP_SIZE && (isEnclosed(patch, Direction.EAST) || isEnclosed(patch, Direction.SOUTH)))
            {
                gaps.addAll(patch);
            }
        }
        road.addAll(gaps);
    }

    /**
     * Adds parts of other materials which the road leads onto, instead of having them at its side.
     */
    private void addContinuations(final Set<BlockPos> connected)
    {
        final Set<BlockPos> remaining = new HashSet<>(connected);
        remaining.removeAll(road);

        final int lengthX = getLength(road, Direction.Axis.X);
        final int lengthZ = getLength(road, Direction.Axis.Z);
        final Set<BlockPos> continuations = new HashSet<>();
        while (!remaining.isEmpty())
        {
            final Set<BlockPos> part = findConnected(Set.of(remaining.iterator().next()), remaining::contains);
            remaining.removeAll(part);

            final Set<BlockPos> contactX = new HashSet<>();
            final Set<BlockPos> contactZ = new HashSet<>();
            boolean isWide = false;
            for (final BlockPos pos : part)
            {
                if (isNextToRoad(pos, Direction.EAST) || isNextToRoad(pos, Direction.WEST))
                {
                    contactX.add(pos);
                }
                if (isNextToRoad(pos, Direction.NORTH) || isNextToRoad(pos, Direction.SOUTH))
                {
                    contactZ.add(pos);
                }
                isWide |= !isCloseToRoad(pos);
            }

            final boolean isEndX = contactZ.isEmpty() && getLength(contactX, Direction.Axis.Z) == lengthZ && lengthZ > 1 && lengthZ < lengthX;
            final boolean isEndZ = contactX.isEmpty() && getLength(contactZ, Direction.Axis.X) == lengthX && lengthX > 1 && lengthX < lengthZ;
            if (isWide || isEndX || isEndZ)
            {
                continuations.addAll(part);
            }
        }
        road.addAll(continuations);
    }

    private boolean isNextToRoad(final BlockPos pos, final Direction direction)
    {
        final BlockPos next = pos.relative(direction);
        return road.contains(next) || road.contains(next.above()) || road.contains(next.below());
    }

    private boolean isCloseToRoad(final BlockPos pos)
    {
        for (final BlockPos other : road)
        {
            if (Math.max(Math.abs(pos.getX() - other.getX()), Math.abs(pos.getZ() - other.getZ())) <= MAX_CURB_WIDTH)
            {
                return true;
            }
        }
        return false;
    }

    private static int getLength(final Set<BlockPos> positions, final Direction.Axis axis)
    {
        final IntSummaryStatistics stats = positions.stream().mapToInt(pos -> pos.get(axis)).summaryStatistics();
        return positions.isEmpty() ? 0 : stats.getMax() - stats.getMin() + 1;
    }

    private boolean isEnclosed(final Set<BlockPos> patch, final Direction direction)
    {
        for (final BlockPos pos : patch)
        {
            final BlockPos next = pos.relative(direction);
            final BlockPos previous = pos.relative(direction.getOpposite());
            if (!road.contains(next) && !patch.contains(next) || !road.contains(previous) && !patch.contains(previous))
            {
                return false;
            }
        }
        return true;
    }

    private boolean reachesEdge()
    {
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (final BlockPos pos : surface.keySet())
        {
            minX = Math.min(minX, pos.getX());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxZ = Math.max(maxZ, pos.getZ());
        }

        for (final BlockPos pos : road)
        {
            if (pos.getX() == minX || pos.getX() == maxX || pos.getZ() == minZ || pos.getZ() == maxZ)
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Curbs form lines, single blocks all over the place are a road made of mixed materials.
     */
    private boolean isScattered(final Set<BlockPos> curbs)
    {
        int single = 0;
        for (final BlockPos pos : curbs)
        {
            if (curbs.stream().noneMatch(other -> !other.equals(pos) && pos.closerThan(other, 3) && surface.get(other).equals(surface.get(pos))))
            {
                single++;
            }
        }
        return single > curbs.size() * MAX_SCATTERED_SHARE;
    }

    /**
     * Gets the material a block is made of, which is the same for different shapes of it.
     */
    private String getMaterial(final BlockPos pos, final BlockState state)
    {
        Block block = state.getBlock();
        if (block instanceof JigsawBlock)
        {
            final CompoundTag data = blueprint.getTileEntityData(BlockPos.ZERO, pos);
            final ResourceLocation id = data == null ? null : ResourceLocation.tryParse(data.getString(TAG_FINAL_STATE).split("\\[")[0]);
            if (id != null)
            {
                block = BuiltInRegistries.BLOCK.getOptional(id).orElse(block);
            }
        }
        else if (block instanceof IMateriallyTexturedBlock texturedBlock && !texturedBlock.getComponents().isEmpty())
        {
            final CompoundTag data = blueprint.getTileEntityData(BlockPos.ZERO, pos);
            if (data != null && data.contains(TAG_TEXTURE_DATA))
            {
                final MaterialTextureData textures = MaterialTextureData.CODEC.parse(NbtOps.INSTANCE, data.get(TAG_TEXTURE_DATA)).result().orElse(MaterialTextureData.EMPTY);
                block = textures.getTexturedComponents().getOrDefault(texturedBlock.getComponents().iterator().next().getId(), block);
            }
        }
        return getBaseName(BuiltInRegistries.BLOCK.getKey(block));
    }

    /**
     * Strips shapes and variants from a block name, e.g. mossy_stone_brick_stairs and stone_bricks both result in stone_brick.
     */
    static String getBaseName(final ResourceLocation id)
    {
        String name = id.getPath();
        for (final String prefix : new String[] {"waxed_", "mossy_", "cracked_", "chiseled_", "cobbled_"})
        {
            if (name.startsWith(prefix))
            {
                name = name.substring(prefix.length());
            }
        }

        for (final String suffix : new String[] {"_stairs", "_stair", "_slab", "_planks", "_block"})
        {
            if (name.endsWith(suffix))
            {
                name = name.substring(0, name.length() - suffix.length());
                break;
            }
        }

        if (name.endsWith("s") && !name.endsWith("ss"))
        {
            name = name.substring(0, name.length() - 1);
        }
        return id.getNamespace() + ":" + name;
    }
}
