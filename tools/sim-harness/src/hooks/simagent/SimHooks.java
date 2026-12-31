package simagent;

import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Replacements for random seeds, the clock and background work. The agent redirects game code here.
 * Loaded by the boot class loader, so every module of the game can reach it.
 */
public final class SimHooks
{
    private static final long BASE_SEED = Long.getLong("sim.seed", 1L);
    private static final long BASE_MILLIS = Long.getLong("sim.baseMillis", 1_700_000_000_000L);
    private static final ConcurrentHashMap<String, AtomicLong> COUNTERS = new ConcurrentHashMap<>();

    private static final ConcurrentHashMap<String, AtomicLong> ORDINALS = new ConcurrentHashMap<>();

    /** Simulated ticks since the measured part of the run started. */
    public static volatile long ticks = 0;

    /** Distinguishes the start-up phase from the measured phase. */
    private static volatile long phase = 0;

    private SimHooks() {}

    /** Restarts every seed sequence, so differences in start-up timing do not carry over. */
    public static void startMeasuring()
    {
        COUNTERS.clear();
        ticks = 0;
        phase = 1;
    }

    public static long seed(final String site)
    {
        // Other threads get their own sequence, so they cannot disturb the one of the server thread.
        final String name = Thread.currentThread().getName();
        final String key = name.equals("Server thread") ? site : site + "@" + name;
        final long count = COUNTERS.computeIfAbsent(key, k -> new AtomicLong()).getAndIncrement();
        return mix(mix(mix(BASE_SEED + phase) ^ key.hashCode()) + count);
    }

    /** Replaces RandomSupport.generateUniqueSeed. */
    public static long minecraftSeed()
    {
        return seed("minecraft");
    }

    public static long millis()
    {
        return BASE_MILLIS + ticks * 50L;
    }

    public static UUID uuid()
    {
        final long high = seed("uuid-high");
        final long low = seed("uuid-low");
        return new UUID((high & ~0xF000L) | 0x4000L, (low & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L);
    }

    /** Replaces Math.random. */
    public static double random()
    {
        return (seed("math-random") >>> 11) * 0x1.0p-53;
    }

    /** Replaces ThreadLocalRandom.current().nextInt(bound). */
    public static int nextInt(final java.util.concurrent.ThreadLocalRandom ignored, final int bound)
    {
        return (int) Long.remainderUnsigned(seed("thread-local"), bound);
    }

    public static void shuffle(final List<?> list)
    {
        Collections.shuffle(list, new Random(seed("shuffle")));
    }

    public static <T> CompletableFuture<T> supplyAsync(final Supplier<T> supplier, final Executor executor)
    {
        if (!Thread.currentThread().getName().equals("Server thread"))
        {
            return CompletableFuture.supplyAsync(supplier, executor);
        }
        return supplyNow(supplier);
    }

    public static <T> CompletableFuture<T> supplyAsync(final Supplier<T> supplier)
    {
        if (!Thread.currentThread().getName().equals("Server thread"))
        {
            return CompletableFuture.supplyAsync(supplier);
        }
        return supplyNow(supplier);
    }

    private static <T> CompletableFuture<T> supplyNow(final Supplier<T> supplier)
    {
        try
        {
            return CompletableFuture.completedFuture(supplier.get());
        }
        catch (final Throwable t)
        {
            return CompletableFuture.failedFuture(t);
        }
    }

    /** Fixed hash for objects that are always created in the same order, instead of one that depends on thread timing. */
    public static int ordinalHash(final String type)
    {
        return (int) mix(ORDINALS.computeIfAbsent(type, k -> new AtomicLong()).incrementAndGet());
    }

    /** Reads the internal state of a random without using it up. */
    public static long peek(final Random random) throws ReflectiveOperationException
    {
        final java.lang.reflect.Field field = Random.class.getDeclaredField("seed");
        field.setAccessible(true);
        return ((AtomicLong) field.get(random)).get();
    }

    private static long mix(long z)
    {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
