package simharness;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.pathfinding.PathfindingUtils;
import com.minecolonies.core.entity.pathfinding.pathjobs.AbstractPathJob;
import com.minecolonies.core.entity.pathfinding.pathjobs.PathJobMoveToLocation;
import com.minecolonies.core.util.WorkerUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import simagent.SimHooks;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.Locale;

/**
 * For each longer path a citizen starts to follow, searches the same route again with other settings and writes down
 * how much of it uses roads. The citizen keeps its own path. Random costs are off for these searches.
 */
final class RouteCheck
{
    private static final int MIN_DISTANCE = 16;
    private static final int UNLIMITED = 200_000;

    private final PrintWriter routes;

    RouteCheck(final java.nio.file.Path out) throws IOException
    {
        routes = new PrintWriter(Files.newBufferedWriter(out.resolve("routes.csv")));
        routes.println("trip,tick,citizen,job,straight,search,blocks,road,cost,reached,nodes,ms");
    }

    private int trip = 0;

    void check(final ICitizenData data, final AbstractEntityCitizen entity, final Path followed) throws ReflectiveOperationException
    {
        if (followed.getNodeCount() < 2 || entity.isPassenger())
        {
            return;
        }
        final BlockPos start = PathfindingUtils.prepareStart(entity);
        final BlockPos end = followed.getEndNode().asBlockPos();
        final double straight = Math.sqrt(start.distSqr(end));
        if (straight < MIN_DISTANCE)
        {
            return;
        }
        trip++;
        final String head = trip + "," + SimHooks.ticks + "," + data.getId() + "," + Movement.job(data) + "," + String.format(Locale.ROOT, "%.1f", straight) + ",";
        write(head + "followed", entity, followed, 0, true, 0, 0);

        final Field average = Movement.findField(entity.getNavigation(), "heuristicAvg");
        final double real = average.getDouble(entity.getNavigation());
        try
        {
            search(head + "same", entity, start, end, false, 1 / 6d, 0);
            search(head + "harder", entity, start, end, true, 1 / 6d, 0);
            search(head + "harderUnlimited", entity, start, end, true, 1 / 6d, UNLIMITED);
            // Starts with a low estimate for the rest of the way, so that nothing cheaper is missed.
            average.setDouble(entity.getNavigation(), -0.9);
            search(head + "best", entity, start, end, false, 1 / 6d, UNLIMITED);
            search(head + "bestCheapRoad", entity, start, end, false, 0.05, UNLIMITED);
            search(head + "bestBySpeed", entity, start, end, false, 1 / 1.69d, UNLIMITED);
        }
        finally
        {
            average.setDouble(entity.getNavigation(), real);
        }
    }

    private void search(
        final String head, final AbstractEntityCitizen entity, final BlockPos start, final BlockPos end, final boolean harder, final double roadCost,
        final int extraNodes) throws ReflectiveOperationException
    {
        final PathJobMoveToLocation job = new PathJobMoveToLocation(entity.level(), start, end, 100 + extraNodes, entity);
        job.setPathingOptions(((com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate) entity.getNavigation()).getPathingOptions());
        job.getPathingOptions().randomnessFactor = 0;
        job.getPathingOptions().onPathCost = roadCost;
        if (harder)
        {
            Movement.findField(job.getPathingOptions(), "searchHarderForRoads").setBoolean(job.getPathingOptions(), true);
        }
        final long before = System.nanoTime();
        final Path path = job.call();
        final double millis = (System.nanoTime() - before) / 1e6;
        if (path != null)
        {
            final double cost = ((com.minecolonies.core.entity.pathfinding.MNode) Movement.field(job, "bestNode")).getCost();
            write(head, entity, path, cost, (Boolean) Movement.field(job, "reachesDestination"), (Integer) Movement.field(job, "totalNodesVisited"), millis);
        }
    }

    private void write(final String head, final AbstractEntityCitizen entity, final Path path, final double cost, final boolean reached, final int nodes, final double millis)
    {
        double blocks = 0;
        double road = 0;
        for (int i = 1; i < path.getNodeCount(); i++)
        {
            final Node from = path.getNode(i - 1);
            final Node to = path.getNode(i);
            final double step = Math.hypot(to.x - from.x, to.z - from.z);
            blocks += step;
            if (WorkerUtil.isPathBlock(entity.level().getBlockState(new BlockPos(to.x, to.y - 1, to.z)).getBlock()))
            {
                road += step;
            }
        }
        routes.println(head + String.format(Locale.ROOT, ",%.1f,%.1f,%.2f,%s,%d,%.2f", blocks, road, cost, reached, nodes, millis));
    }

    void close()
    {
        routes.close();
    }
}
