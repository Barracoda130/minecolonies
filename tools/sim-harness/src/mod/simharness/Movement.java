package simharness;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import com.minecolonies.core.util.WorkerUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import simagent.SimHooks;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Measures how citizens get around. Only reads, so it must not change the outcome of a run.
 * Roads are the path blocks known to every version of the mod, so versions are judged alike.
 */
final class Movement
{
    /** Horizontal blocks in one tick that no citizen can walk. */
    private static final double TELEPORT = 1.5;

    /** Upper limits in ticks since stepping on or off a road, for the speed table. */
    private static final int[] SINCE = {5, 10, 20, 40, Integer.MAX_VALUE};

    /** Blocks and ticks walked per time since stepping on (1) or off (0) a road. */
    private final double[][] speedBlocks = new double[2][SINCE.length];
    private final long[][] speedTicks = new long[2][SINCE.length];

    /** Sets the road speed of citizens every tick, instead of whenever the mod checks for it. */
    private final boolean exactRoadSpeed = Boolean.getBoolean("sim.exactRoadSpeed");
    private final RouteCheck routes;

    private final PrintWriter events;
    private final PrintWriter legs;
    private final java.nio.file.Path out;
    private final Map<Integer, Walker> walkers = new TreeMap<>();

    private static final class Walker
    {
        private String job = "none";
        private AbstractEntityCitizen entity;
        private Vec3 last;
        private double peak;
        private int stuckLevel;
        private Path path;
        private Vec3 legStart;
        private long legTick;
        private double legWalked;
        private int still;
        private int longestStill;

        private Map<String, Integer> carried;
        private boolean onRoad;
        private int sinceChange;

        private double walked, road, farmland, leaves;
        private long walkTicks, roadTicks, pathTicks, stillTicks;
    }

    Movement(final java.nio.file.Path out) throws IOException
    {
        this.out = out;
        events = new PrintWriter(Files.newBufferedWriter(out.resolve("events.csv")));
        events.println("tick,type,citizen,job,x,y,z,value,detail");
        legs = new PrintWriter(Files.newBufferedWriter(out.resolve("legs.csv")));
        legs.println("startTick,citizen,job,ticks,straight,walked,missedBy,longestStill");
        routes = Boolean.getBoolean("sim.routes") ? new RouteCheck(out) : null;
        NeoForge.EVENT_BUS.addListener(this::onDamage);
        NeoForge.EVENT_BUS.addListener(this::onDeath);
        NeoForge.EVENT_BUS.addListener(this::onTrample);
    }

    private void onDamage(final LivingDamageEvent.Post event)
    {
        if (event.getEntity() instanceof AbstractEntityCitizen citizen && citizen.getCitizenData() != null)
        {
            event("damage", citizen.getCitizenData(), citizen.position(), event.getNewDamage(), event.getSource().getMsgId());
        }
    }

    private void onDeath(final LivingDeathEvent event)
    {
        if (event.getEntity() instanceof AbstractEntityCitizen citizen && citizen.getCitizenData() != null)
        {
            event("death", citizen.getCitizenData(), citizen.position(), 1, event.getSource().getMsgId());
        }
    }

    private void onTrample(final BlockEvent.FarmlandTrampleEvent event)
    {
        if (event.getEntity() instanceof AbstractEntityCitizen citizen && citizen.getCitizenData() != null)
        {
            event("trample", citizen.getCitizenData(), citizen.position(), event.getFallDistance(), event.isCanceled() ? "cancelled" : "");
        }
    }

    private void event(final String type, final ICitizenData data, final Vec3 pos, final double value, final String detail)
    {
        events.println(SimHooks.ticks + "," + type + "," + data.getId() + "," + job(data) + "," + number(pos.x) + "," + number(pos.y) + "," + number(pos.z) + "," + number(value) + "," + detail);
    }

    static String job(final ICitizenData data)
    {
        return data.getJob() == null ? "none" : data.getJob().getJobRegistryEntry().getKey().getPath();
    }

    private static String number(final double value)
    {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }

    void tick(final List<ICitizenData> citizens) throws ReflectiveOperationException
    {
        for (final ICitizenData data : citizens)
        {
            final Walker w = walkers.computeIfAbsent(data.getId(), id -> new Walker());
            final AbstractEntityCitizen entity = data.getEntity().orElse(null);
            w.job = job(data);
            if (entity != w.entity)
            {
                endLeg(data, w);
                w.entity = entity;
                w.last = null;
            }
            if (w.job.equals("deliveryman"))
            {
                carry(data, w);
            }
            if (entity != null)
            {
                follow(data, w, entity);
            }
        }
    }

    /** Writes down what a courier picks up (positive) and hands over (negative). */
    private void carry(final ICitizenData data, final Walker w)
    {
        final Map<String, Integer> now = new TreeMap<>();
        for (int i = 0; i < data.getInventory().getSlots(); i++)
        {
            final ItemStack stack = data.getInventory().getStackInSlot(i);
            if (!stack.isEmpty())
            {
                now.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), Integer::sum);
            }
        }
        if (w.carried != null && !w.carried.equals(now))
        {
            final Map<String, Integer> change = new TreeMap<>(now);
            w.carried.forEach((item, count) -> change.merge(item, -count, Integer::sum));
            final Vec3 pos = data.getEntity().map(AbstractEntityCitizen::position).orElse(w.last == null ? Vec3.ZERO : w.last);
            change.forEach((item, count) -> {
                if (count != 0)
                {
                    event("carry", data, pos, count, item);
                }
            });
        }
        w.carried = now;
    }

    private void follow(final ICitizenData data, final Walker w, final AbstractEntityCitizen entity) throws ReflectiveOperationException
    {
        final Vec3 pos = entity.position();
        if (w.last == null)
        {
            w.last = pos;
            w.peak = pos.y;
        }

        final double moved = pos.subtract(w.last).horizontalDistance();
        final boolean teleported = moved > TELEPORT;
        if (teleported)
        {
            final String state = entity instanceof EntityCitizen citizen ? String.valueOf(citizen.getCitizenAI().getState()) : "";
            event("teleport", data, w.last, moved, state + " stuck level " + w.stuckLevel);
            w.peak = pos.y;
        }

        final int level = stuckLevel(entity);
        if (level > w.stuckLevel)
        {
            event("stuck", data, pos, level, "");
        }
        w.stuckLevel = level;

        w.peak = Math.max(w.peak, pos.y);
        if (entity.onGround() || entity.isInWater() || entity.isPassenger() || entity.onClimbable())
        {
            if (entity.onGround() && w.peak - pos.y >= 3.5)
            {
                event("drop", data, pos, w.peak - pos.y, "");
            }
            w.peak = pos.y;
        }

        final Path path = entity.getNavigation().getPath();
        final boolean following = path != null && !path.isDone();
        if (path != w.path || !following)
        {
            endLeg(data, w);
            if (following)
            {
                w.path = path;
                w.legStart = pos;
                w.legTick = SimHooks.ticks;
                w.legWalked = 0;
                w.still = w.longestStill = 0;
                if (routes != null)
                {
                    routes.check(data, entity, path);
                }
            }
        }

        if (following)
        {
            w.pathTicks++;
            w.legWalked += teleported ? 0 : moved;
            if (moved < 0.01)
            {
                w.stillTicks++;
                w.longestStill = Math.max(w.longestStill, ++w.still);
            }
            else
            {
                w.still = 0;
            }
        }

        if (!teleported && moved > 0.01 && !entity.isPassenger())
        {
            final BlockState ground = entity.level().getBlockState(BlockPos.containing(pos.x, pos.y - 0.2, pos.z));
            w.walked += moved;
            w.walkTicks++;
            final boolean road = WorkerUtil.isPathBlock(ground.getBlock());
            w.sinceChange = road == w.onRoad ? w.sinceChange + 1 : 0;
            w.onRoad = road;
            int bucket = 0;
            while (w.sinceChange >= SINCE[bucket])
            {
                bucket++;
            }
            speedBlocks[road ? 1 : 0][bucket] += moved;
            speedTicks[road ? 1 : 0][bucket]++;
            if (WorkerUtil.isPathBlock(ground.getBlock()))
            {
                w.road += moved;
                w.roadTicks++;
            }
            if (ground.getBlock() instanceof FarmBlock)
            {
                w.farmland += moved;
            }
            if (ground.is(BlockTags.LEAVES))
            {
                w.leaves += moved;
            }
        }
        w.last = pos;

        if (exactRoadSpeed && entity.getNavigation() instanceof MinecoloniesAdvancedPathNavigate navigation)
        {
            findField(navigation, "isOnPathBlock").set(navigation, WorkerUtil.isPathBlock(entity.level().getBlockState(BlockPos.containing(pos.x, pos.y - 0.2, pos.z)).getBlock()));
            navigation.getSpeedFactor();
        }
    }

    private void endLeg(final ICitizenData data, final Walker w)
    {
        if (w.path != null && w.last != null)
        {
            final long ticks = SimHooks.ticks - w.legTick;
            final double straight = w.last.subtract(w.legStart).horizontalDistance();
            legs.println(w.legTick + "," + data.getId() + "," + w.job + "," + ticks + "," + number(straight) + "," + number(w.legWalked) + ","
                + number(Math.sqrt(w.path.getTarget().distToCenterSqr(w.last))) + "," + w.longestStill);
        }
        w.path = null;
    }

    private static int stuckLevel(final AbstractEntityCitizen entity) throws ReflectiveOperationException
    {
        final Object handler = field(entity.getNavigation(), "stuckHandler");
        return handler == null ? 0 : (Integer) field(handler, "stuckLevel");
    }

    static Object field(final Object owner, final String name) throws ReflectiveOperationException
    {
        return findField(owner, name).get(owner);
    }

    static Field findField(final Object owner, final String name) throws ReflectiveOperationException
    {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass())
        {
            for (final Field field : type.getDeclaredFields())
            {
                if (field.getName().equals(name))
                {
                    field.setAccessible(true);
                    return field;
                }
            }
        }
        throw new NoSuchFieldException(name);
    }

    void close() throws IOException
    {
        events.close();
        legs.close();
        if (routes != null)
        {
            routes.close();
        }
        try (PrintWriter speed = new PrintWriter(Files.newBufferedWriter(out.resolve("speed.csv"))))
        {
            speed.println("road,ticksSinceChangeBelow,blocks,ticks,blocksPerSecond");
            for (int road = 0; road < 2; road++)
            {
                for (int i = 0; i < SINCE.length; i++)
                {
                    speed.println(road + "," + (SINCE[i] == Integer.MAX_VALUE ? "any" : SINCE[i]) + "," + number(speedBlocks[road][i]) + "," + speedTicks[road][i] + ","
                        + number(20 * speedBlocks[road][i] / Math.max(1, speedTicks[road][i])));
                }
            }
        }
        try (PrintWriter totals = new PrintWriter(Files.newBufferedWriter(out.resolve("movement.csv"))))
        {
            totals.println("citizen,job,walked,road,farmland,leaves,walkTicks,roadTicks,pathTicks,stillTicks");
            walkers.forEach((id, w) -> totals.println(id + "," + w.job + "," + number(w.walked) + "," + number(w.road) + "," + number(w.farmland) + "," + number(w.leaves)
                + "," + w.walkTicks + "," + w.roadTicks + "," + w.pathTicks + "," + w.stillTicks));
        }
    }
}
