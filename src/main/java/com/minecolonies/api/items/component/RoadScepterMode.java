package com.minecolonies.api.items.component;

import com.ldtteam.common.codec.Codecs;
import com.minecolonies.core.entity.pathfinding.roads.RoadMarkType;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

/**
 * Modes of the road scepter.
 *
 * @param mark the mark it applies.
 * @param area whether it applies it to an area, instead of single blocks.
 */
public record RoadScepterMode(RoadMarkType mark, boolean area)
{
    public static final RoadScepterMode EMPTY = new RoadScepterMode(RoadMarkType.ROAD, false);

    public static final Codec<RoadScepterMode> CODEC = RecordCodecBuilder.create(
      builder -> builder
        .group(Codecs.forEnum(RoadMarkType.class).fieldOf("mark").forGetter(RoadScepterMode::mark),
          Codec.BOOL.fieldOf("area").forGetter(RoadScepterMode::area))
        .apply(builder, RoadScepterMode::new));

    public static final StreamCodec<ByteBuf, RoadScepterMode> STREAM_CODEC = StreamCodec.composite(
      ByteBufCodecs.idMapper(ord -> RoadMarkType.values()[ord], RoadMarkType::ordinal), RoadScepterMode::mark,
      ByteBufCodecs.BOOL, RoadScepterMode::area,
      RoadScepterMode::new);

    public void writeToItemStack(final ItemStack itemStack)
    {
        itemStack.set(ModDataComponents.ROAD_SCEPTER_MODE, this);
    }

    public static RoadScepterMode readFromItemStack(final ItemStack itemStack)
    {
        return itemStack.getOrDefault(ModDataComponents.ROAD_SCEPTER_MODE, RoadScepterMode.EMPTY);
    }
}
