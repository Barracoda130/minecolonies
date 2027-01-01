package com.minecolonies.core.debug.pathtest;

import com.minecolonies.api.util.BlockPosUtil;
import com.minecolonies.api.util.Log;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

import static com.minecolonies.api.util.constant.Constants.TICKS_SECOND;
import static com.minecolonies.api.util.constant.translation.CommandTranslationConstants.*;

/**
 * Sends a number of citizens along every path test, and reports how they did once all of them are done.
 */
public class PathTestRun
{
    /**
     * Folder for the results, within the game or server folder.
     */
    private static final String RESULT_FOLDER = "minecolonies_path_tests";

    /**
     * Ticks after which citizens give up: 5 minutes, which is long enough for the stuck handling to teleport them.
     */
    private static final int MAX_TICKS = 5 * 60 * TICKS_SECOND;

    /**
     * Furthest distance citizens can be sent, the navigation refuses to walk further than 900.
     */
    private static final int MAX_DISTANCE = 890;

    /**
     * The current run, if any.
     */
    @Nullable
    private static PathTestRun current = null;

    private final MinecraftServer       server;
    private final UUID                  player;
    private final List<PathTest>        tests;
    private final List<PathTestCitizen> citizens = new ArrayList<>();

    private PathTestRun(final ServerPlayer player, final List<PathTest> tests)
    {
        this.server = player.server;
        this.player = player.getUUID();
        this.tests = tests;
    }

    /**
     * Start a run in the dimension of the player, stopping the previous one.
     *
     * @param player the player to report to.
     * @param count  the number of citizens for each path.
     * @return true if started, false if there is no usable path.
     */
    public static boolean start(@NotNull final ServerPlayer player, final int count)
    {
        stop();

        final ServerLevel level = player.serverLevel();
        final List<PathTest> tests = new ArrayList<>();
        for (final PathTest test : PathTestSaveData.get(level).getTests())
        {
            if (!test.isComplete())
            {
                continue;
            }

            if (isReady(level, test.start()) && isReady(level, test.end()) && BlockPosUtil.dist(test.start(), test.end()) <= MAX_DISTANCE)
            {
                tests.add(test);
            }
            else
            {
                player.sendSystemMessage(Component.translatable(COMMAND_PATH_TEST_TOO_FAR, test.getLetters()).withStyle(ChatFormatting.YELLOW));
            }
        }

        if (tests.isEmpty())
        {
            return false;
        }

        final PathTestRun run = new PathTestRun(player, tests);
        for (final PathTest test : tests)
        {
            for (int i = 0; i < count; i++)
            {
                final PathTestCitizen citizen = new PathTestCitizen(level, test);
                level.addFreshEntity(citizen);
                run.citizens.add(citizen);
            }
        }
        current = run;
        return true;
    }

    private static boolean isReady(final ServerLevel level, final BlockPos pos)
    {
        return level.isLoaded(pos) && level.isPositionEntityTicking(pos);
    }

    /**
     * Stop the current run, reporting what was measured so far.
     *
     * @return true if there was one.
     */
    public static boolean stop()
    {
        if (current == null)
        {
            return false;
        }

        final PathTestRun run = current;
        current = null;
        run.citizens.forEach(citizen -> citizen.finish(PathTestCitizen.Result.STOPPED));
        run.report();
        return true;
    }

    @SubscribeEvent
    public static void onServerTick(@NotNull final ServerTickEvent.Post event)
    {
        if (current == null)
        {
            return;
        }

        current.citizens.forEach(citizen -> citizen.update(MAX_TICKS));
        if (current.citizens.stream().allMatch(citizen -> citizen.getResult() != null))
        {
            stop();
        }
    }

    @SubscribeEvent
    public static void onServerStopping(@NotNull final ServerStoppingEvent event)
    {
        stop();
    }

    /**
     * Tells the player the results of each path, and writes those of each citizen to a file.
     */
    private void report()
    {
        tests.forEach(test -> tell(summarize(test)));

        final Path file = server.getServerDirectory().resolve(RESULT_FOLDER).resolve(Util.getFilenameFormattedDateTime() + ".csv").toAbsolutePath().normalize();
        try
        {
            Files.createDirectories(file.getParent());
            Files.write(file, createTable());
            tell(Component.translatable(COMMAND_PATH_TEST_SAVED,
              Component.literal(file.getFileName().toString())
                .withStyle(style -> style.withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, file.toString())))));
        }
        catch (final IOException e)
        {
            Log.getLogger().error("Could not save path test results to " + file, e);
            tell(Component.translatable(COMMAND_PATH_TEST_NOT_SAVED).withStyle(ChatFormatting.RED));
        }
    }

    private void tell(final Component message)
    {
        final ServerPlayer receiver = server.getPlayerList().getPlayer(player);
        if (receiver != null)
        {
            receiver.sendSystemMessage(message);
        }
    }

    private Component summarize(final PathTest test)
    {
        final List<PathTestCitizen> all = citizens.stream().filter(citizen -> citizen.getTest() == test).toList();
        final List<PathTestCitizen> arrived = all.stream().filter(citizen -> citizen.getResult() == PathTestCitizen.Result.ARRIVED).toList();
        final Component count = Component.translatable(COMMAND_PATH_TEST_ARRIVED, test.getLetters(), arrived.size(), all.size())
          .withStyle(arrived.size() == all.size() ? ChatFormatting.GREEN : ChatFormatting.RED);
        final int teleports = all.stream().mapToInt(PathTestCitizen::getTeleports).sum();
        final long stuck = all.stream().filter(citizen -> citizen.getHighestStuckLevel() > 0).count();
        if (arrived.isEmpty())
        {
            return Component.translatable(COMMAND_PATH_TEST_SUMMARY_NONE, count, stuck, teleports);
        }

        final double walked = average(arrived, PathTestCitizen::getWalkedDistance);
        final double road = average(arrived, PathTestCitizen::getRoadDistance);
        final MutableComponent summary = Component.translatable(COMMAND_PATH_TEST_SUMMARY,
          count,
          number(average(arrived, PathTestCitizen::getTicks) / TICKS_SECOND),
          number(walked),
          Math.round(walked == 0 ? 0 : road / walked * 100),
          stuck,
          teleports);

        final double lane = arrived.stream().mapToDouble(PathTestCitizen::getLaneDistance).sum();
        if (lane > 0)
        {
            final double centre = arrived.stream().mapToDouble(PathTestCitizen::getCentreSum).sum() / lane;
            summary.append(" ").append(Component.translatable(COMMAND_PATH_TEST_SUMMARY_CENTRE, number(centre)));
        }
        return summary;
    }

    private static double average(final List<PathTestCitizen> citizens, final ToDoubleFunction<PathTestCitizen> value)
    {
        return citizens.stream().mapToDouble(value).average().orElse(0);
    }

    private static String number(final double value)
    {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    /**
     * @return the lines of the result file, one for each citizen.
     */
    private List<String> createTable()
    {
        final List<String> lines = new ArrayList<>();
        lines.add("path,citizen,start,end,result,seconds,straight_distance,walked_distance,road_distance,rail_distance,remaining_distance,"
                    + "standing_seconds,searches,failed_searches,searched_nodes,highest_stuck_level,teleports,damage,centre_distance,right_of_centre");
        int number = 0;
        PathTest lastTest = null;
        for (final PathTestCitizen citizen : citizens)
        {
            final PathTest test = citizen.getTest();
            number = test == lastTest ? number + 1 : 1;
            lastTest = test;
            lines.add(String.join(",",
              test.getLetters(),
              String.valueOf(number),
              position(test.start()),
              position(test.end()),
              String.valueOf(citizen.getResult()).toLowerCase(Locale.ROOT),
              decimal(citizen.getTicks() / (double) TICKS_SECOND),
              decimal(citizen.getStraightDistance()),
              decimal(citizen.getWalkedDistance()),
              decimal(citizen.getRoadDistance()),
              decimal(citizen.getRailDistance()),
              decimal(citizen.getRemainingDistance()),
              decimal(citizen.getStandingTicks() / (double) TICKS_SECOND),
              String.valueOf(citizen.getSearches()),
              String.valueOf(citizen.getFailedSearches()),
              String.valueOf(citizen.getSearchedNodes()),
              String.valueOf(citizen.getHighestStuckLevel()),
              String.valueOf(citizen.getTeleports()),
              decimal(citizen.getDamage()),
              laneAverage(citizen.getCentreSum(), citizen),
              laneAverage(citizen.getRightSum(), citizen)));
        }
        return lines;
    }

    /**
     * @return the average of a sum over the distance walked in lanes, empty if there was none.
     */
    private static String laneAverage(final double sum, final PathTestCitizen citizen)
    {
        return citizen.getLaneDistance() > 0 ? decimal(sum / citizen.getLaneDistance()) : "";
    }

    private static String position(final BlockPos pos)
    {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static String decimal(final double value)
    {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
