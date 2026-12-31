package simharness;

import com.ldtteam.structurize.storage.ServerStructurePackLoader;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.TickRateStateMachine;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.TickingTransition;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.util.MathUtils;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.pathfinding.Pathfinding;
import com.minecolonies.core.util.BackUpHelper;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import simagent.SimHooks;

import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Loads one saved colony, runs it for a fixed number of ticks as fast as possible and records what happened.
 * Does nothing unless started by run_sim.py.
 */
@Mod("simharness")
public class SimHarness
{
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Ticks at normal speed before measuring, so chunks and styles can finish loading. */
    private static final int WARMUP_TICKS = 200;

    private final Path out;
    private final long runTicks = Long.getLong("sim.ticks", 24000L);
    private final int hashEvery = Integer.getInteger("sim.hashEvery", 1);
    private final int sampleEvery = Integer.getInteger("sim.sampleEvery", 20);
    private final boolean syncPaths = !Boolean.getBoolean("sim.threadedPaths");

    private final boolean stress = Boolean.getBoolean("sim.stress");

    private int warmup = 0;
    private boolean measuring = false;
    private boolean finished = false;
    private long measureStart;
    private long lastReport;
    private ServerPlayer player;
    private EmbeddedChannel channel;
    private PrintWriter samples;
    private PrintWriter hashes;
    private Movement movement;
    private static long pathSearches;
    private static long pathNanos;
    private final List<ChunkPos> chunks = new ArrayList<>();
    private final Map<String, Integer> startStatistics = new TreeMap<>();

    public SimHarness()
    {
        final String dir = System.getProperty("sim.out");
        out = dir == null ? null : Path.of(dir);
        if (out != null)
        {
            NeoForge.EVENT_BUS.addListener(this::onStarted);
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, this::hideTickTimes);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::beforeTick);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::afterTick);
        }
    }

    private void onStarted(final ServerStartedEvent event)
    {
        final MinecraftServer server = event.getServer();
        final GameRules rules = server.getGameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        rules.getRule(GameRules.RULE_DO_TRADER_SPAWNING).set(false, server);
        rules.getRule(GameRules.RULE_DO_PATROL_SPAWNING).set(false, server);
        rules.getRule(GameRules.RULE_DOINSOMNIA).set(false, server);
        server.tickRateManager().setFrozen(true);
        for (final ServerLevel level : server.getAllLevels())
        {
            level.noSave = true;
        }

        final String[] box = System.getProperty("sim.chunks").split(",");
        // Keeps the spawn chunks, and the player while joining, inside the area that is loaded anyway.
        server.overworld().setDefaultSpawnPos(new BlockPos((Integer.parseInt(box[0]) + Integer.parseInt(box[2])) * 8, 100, (Integer.parseInt(box[1]) + Integer.parseInt(box[3])) * 8), 0);
        for (int x = Integer.parseInt(box[0]); x <= Integer.parseInt(box[2]); x++)
        {
            for (int z = Integer.parseInt(box[1]); z <= Integer.parseInt(box[3]); z++)
            {
                chunks.add(new ChunkPos(x, z));
                server.overworld().setChunkForced(x, z, true);
            }
        }
    }

    /**
     * MineColonies slows down its AI and the colony after a slow tick, which would tie the result to the load on this computer.
     * This has to happen before its own listeners, because the colony ticks in one of them.
     */
    private void hideTickTimes(final ServerTickEvent.Pre event)
    {
        java.util.Arrays.fill(event.getServer().getTickTimesNanos(), 0L);
        TickRateStateMachine.slownessFactor = 1.0D;
    }

    private void beforeTick(final ServerTickEvent.Pre event)
    {
        if (measuring)
        {
            SimHooks.ticks++;
            // Imitates a busy computer. Deliberately not seeded: the result must not depend on it.
            if (stress && java.util.concurrent.ThreadLocalRandom.current().nextInt(100) == 0)
            {
                java.util.concurrent.locks.LockSupport.parkNanos(70_000_000L);
            }
        }
    }

    private void afterTick(final ServerTickEvent.Post event)
    {
        if (finished)
        {
            return;
        }
        final MinecraftServer server = event.getServer();
        try
        {
            if (!measuring)
            {
                if (++warmup >= WARMUP_TICKS && isLoaded(server.overworld()))
                {
                    startMeasuring(server);
                }
                else if (warmup > WARMUP_TICKS * 10)
                {
                    throw new IllegalStateException("World did not finish loading");
                }
                return;
            }
            record(server);
            if (SimHooks.ticks >= runTicks)
            {
                finish(server, "completed");
            }
        }
        catch (final Throwable t)
        {
            LOGGER.error("Simulation failed", t);
            finish(server, "failed: " + t);
        }
    }

    private boolean isLoaded(final ServerLevel level)
    {
        final ServerStructurePackLoader.ServerLoadingState state = ServerStructurePackLoader.loadingState;
        if (state != ServerStructurePackLoader.ServerLoadingState.FINISHED_LOADING && state != ServerStructurePackLoader.ServerLoadingState.FINISHED_SYNCING)
        {
            return false;
        }
        for (final ChunkPos pos : chunks)
        {
            if (!level.isPositionEntityTicking(pos.getWorldPosition()) || !level.areEntitiesLoaded(pos.toLong()))
            {
                return false;
            }
        }
        return true;
    }

    private void startMeasuring(final MinecraftServer server) throws Exception
    {
        final ServerLevel level = server.overworld();
        LOGGER.info("SIM warm-up took {} ticks, {} chunks loaded", warmup, chunks.size());
        SimHooks.startMeasuring();
        setStatic(TickingTransition.class, "tickOffsetVariant", 0);
        level.random.setSeed(SimHooks.seed("level"));
        MathUtils.RANDOM.setSeed(SimHooks.seed("math"));
        level.setDayTime(0);
        if (syncPaths)
        {
            setStatic(Pathfinding.class, "executor", new DirectExecutor());
        }

        sortLoadOrder(level);

        final Path colonyFile = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("minecolonies/minecraft/overworld/colony1.dat");
        Files.createDirectories(colonyFile.getParent());
        Files.copy(Path.of(System.getProperty("sim.colony")), colonyFile, StandardCopyOption.REPLACE_EXISTING);
        BackUpHelper.loadColonyBackup(1, Level.OVERWORLD, false, true);
        final IColony colony = colony();
        if (colony == null)
        {
            throw new IllegalStateException("Colony was not loaded");
        }

        startStatistics.putAll(statistics(colony));
        addPlayer(server, level, colony.getCenter());
        colony.getPackageManager().addImportantColonyPlayer(player);
        colony.getPackageManager().addCloseSubscriber(player);

        // Exports contain no entities. The game would only recreate the citizens after a few minutes.
        final List<ICitizenData> citizens = new ArrayList<>(colony.getCitizenManager().getCitizens());
        citizens.sort(Comparator.comparingInt(ICitizenData::getId));
        citizens.forEach(ICitizenData::updateEntityIfNecessary);
        LOGGER.info("SIM {} of {} citizens spawned", citizens.stream().filter(c -> c.getEntity().isPresent()).count(), citizens.size());

        samples = new PrintWriter(Files.newBufferedWriter(out.resolve("samples.csv")));
        samples.println("tick,citizen,job,x,y,z,ground,feet,health,saturation,ai,work");
        hashes = new PrintWriter(Files.newBufferedWriter(out.resolve("hashes.csv")));
        hashes.println("tick,loaded,positions,levelRandom,mathRandom,entities");

        movement = new Movement(out);

        server.tickRateManager().setFrozen(false);
        server.tickRateManager().requestGameToSprint((int) runTicks + 100);
        measuring = true;
        measureStart = lastReport = System.nanoTime();
    }

    private void addPlayer(final MinecraftServer server, final ServerLevel level, final BlockPos center)
    {
        final CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(new UUID(1, 1), "sim-player"), false);
        player = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
        final Connection connection = new Connection(PacketFlow.SERVERBOUND);
        channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        // Creative and high above the colony: nearby for crops and colony ticking, but out of everyone's way.
        player.setGameMode(GameType.CREATIVE);
        player.teleportTo(level, center.getX(), center.getY() + 100, center.getZ(), 0, 0);
        player.setNoGravity(true);
    }

    private static Map<String, Integer> statistics(final IColony colony)
    {
        final Map<String, Integer> stats = new TreeMap<>();
        for (final String type : colony.getStatisticsManager().getStatTypes())
        {
            stats.put(type, colony.getStatisticsManager().getStatTotal(type));
        }
        return stats;
    }

    private static IColony colony()
    {
        return IColonyManager.getInstance().getColonyByDimension(1, Level.OVERWORLD);
    }

    private void record(final MinecraftServer server) throws Exception
    {
        final long tick = SimHooks.ticks;
        channel.outboundMessages().clear();
        final IColony colony = colony();
        final List<ICitizenData> citizens = new ArrayList<>(colony.getCitizenManager().getCitizens());
        citizens.sort(Comparator.comparingInt(ICitizenData::getId));

        movement.tick(citizens);

        if (tick % hashEvery == 0)
        {
            long hash = 1;
            int loaded = 0;
            for (final ICitizenData data : citizens)
            {
                final AbstractEntityCitizen entity = data.getEntity().orElse(null);
                hash = hash * 31 + data.getId();
                if (entity != null)
                {
                    loaded++;
                    hash = hash * 31 + Double.doubleToLongBits(entity.getX());
                    hash = hash * 31 + Double.doubleToLongBits(entity.getY());
                    hash = hash * 31 + Double.doubleToLongBits(entity.getZ());
                }
            }
            int entities = 0;
            for (final Entity ignored : server.overworld().getAllEntities())
            {
                entities++;
            }
            hashes.println(tick + "," + loaded + "," + Long.toHexString(hash) + "," + randomState(server.overworld().random) + "," + Long.toHexString(SimHooks.peek(MathUtils.RANDOM)) + "," + entities);
        }

        if (tick % sampleEvery == 0)
        {
            for (final ICitizenData data : citizens)
            {
                final AbstractEntityCitizen entity = data.getEntity().orElse(null);
                final String job = data.getJob() == null ? "none" : data.getJob().getJobRegistryEntry().getKey().getPath();
                if (entity == null)
                {
                    samples.println(tick + "," + data.getId() + "," + job + ",,,,,,,,,");
                    continue;
                }
                final BlockPos feet = entity.blockPosition();
                String ai = "";
                String work = "";
                if (entity instanceof EntityCitizen citizen)
                {
                    ai = String.valueOf(citizen.getCitizenAI().getState());
                    if (citizen.getCitizenJobHandler().getWorkAI() != null)
                    {
                        work = String.valueOf(citizen.getCitizenJobHandler().getWorkAI().getStateAI().getState());
                    }
                }
                samples.println(tick + "," + data.getId() + "," + job + "," + entity.getX() + "," + entity.getY() + "," + entity.getZ() + ","
                    + name(server.overworld(), feet.below()) + "," + name(server.overworld(), feet) + "," + entity.getHealth() + "," + data.getSaturation() + "," + ai + "," + work);
            }
        }

        if (tick % 1000 == 0)
        {
            final long now = System.nanoTime();
            final long used = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20;
            final String line = String.format("tick %d/%d, %.0f TPS, %d MB used", tick, runTicks, 1000 / ((now - lastReport) / 1e9), used);
            lastReport = now;
            LOGGER.info("SIM {}", line);
            Files.writeString(out.resolve("status.txt"), line + System.lineSeparator());
            samples.flush();
            hashes.flush();
        }
    }

    private static String name(final ServerLevel level, final BlockPos pos)
    {
        return level.getBlockState(pos).getBlockHolder().unwrapKey().map(k -> k.location().toString()).orElse("?");
    }

    private void finish(final MinecraftServer server, final String result)
    {
        finished = true;
        try
        {
            final double seconds = (System.nanoTime() - measureStart) / 1e9;
            if (samples != null)
            {
                samples.close();
                hashes.close();
                movement.close();
            }
            final StringBuilder json = new StringBuilder("{\n");
            json.append("  \"result\": \"").append(result.replace("\\", "/").replace("\"", "'")).append("\",\n");
            json.append("  \"ticks\": ").append(SimHooks.ticks).append(",\n");
            json.append("  \"seconds\": ").append(String.format(java.util.Locale.ROOT, "%.1f", seconds)).append(",\n");
            json.append("  \"averageTps\": ").append(String.format(java.util.Locale.ROOT, "%.1f", SimHooks.ticks / seconds)).append(",\n");
            json.append("  \"pathSearches\": ").append(pathSearches).append(",\n");
            json.append("  \"pathSeconds\": ").append(String.format(java.util.Locale.ROOT, "%.2f", pathNanos / 1e9)).append(",\n");
            json.append("  \"warmupTicks\": ").append(warmup).append(",\n  \"statistics\": {");
            final IColony colony = colony();
            if (colony != null)
            {
                // Only what happened during this run, not the whole history of the save.
                final Map<String, Integer> stats = statistics(colony);
                stats.replaceAll((type, total) -> total - startStatistics.getOrDefault(type, 0));
                stats.values().removeIf(change -> change == 0);
                String separator = "\n";
                for (final Map.Entry<String, Integer> entry : stats.entrySet())
                {
                    json.append(separator).append("    \"").append(entry.getKey().replace("\"", "'")).append("\": ").append(entry.getValue());
                    separator = ",\n";
                }
            }
            json.append("\n  }\n}\n");
            Files.writeString(out.resolve("result.json"), json);
        }
        catch (final Exception e)
        {
            LOGGER.error("Could not write the simulation result", e);
        }
        LOGGER.info("SIM finished: {}", result);
        server.halt(false);
    }

    /** Chunks finish loading in a random order, which decides the order they are ticked in. */
    @SuppressWarnings("unchecked")
    private static void sortLoadOrder(final ServerLevel level) throws ReflectiveOperationException
    {
        final Object map = level.getChunkSource().chunkMap;
        for (final String name : new String[] {"updatingChunkMap", "visibleChunkMap"})
        {
            final Field field = ChunkMap.class.getDeclaredField(name);
            field.setAccessible(true);
            final Long2ObjectLinkedOpenHashMap<ChunkHolder> old = (Long2ObjectLinkedOpenHashMap<ChunkHolder>) field.get(map);
            final long[] keys = old.keySet().toLongArray();
            java.util.Arrays.sort(keys);
            final Long2ObjectLinkedOpenHashMap<ChunkHolder> sorted = new Long2ObjectLinkedOpenHashMap<>(keys.length);
            for (final long key : keys)
            {
                sorted.put(key, old.get(key));
            }
            if (java.lang.reflect.Modifier.isFinal(field.getModifiers()))
            {
                old.clear();
                old.putAll(sorted);
            }
            else
            {
                field.set(map, sorted);
            }
        }
        final Field tickers = Level.class.getDeclaredField("blockEntityTickers");
        tickers.setAccessible(true);
        ((List<TickingBlockEntity>) tickers.get(level)).sort(Comparator.comparingLong(t -> t.getPos().asLong()));
    }

    private static void setStatic(final Class<?> owner, final String name, final Object value) throws ReflectiveOperationException
    {
        final Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    private static String randomState(final Object random) throws ReflectiveOperationException
    {
        for (Class<?> type = random.getClass(); type != null; type = type.getSuperclass())
        {
            for (final Field field : type.getDeclaredFields())
            {
                if (field.getName().equals("seed"))
                {
                    field.setAccessible(true);
                    return Long.toHexString(((Number) field.get(random)).longValue());
                }
            }
        }
        return "?";
    }

    /** Runs each path search on the thread that asks for it. */
    private static final class DirectExecutor extends ThreadPoolExecutor
    {
        private DirectExecutor()
        {
            super(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
        }

        @Override
        public void execute(final Runnable command)
        {
            final long start = System.nanoTime();
            command.run();
            pathNanos += System.nanoTime() - start;
            pathSearches++;
        }
    }
}
