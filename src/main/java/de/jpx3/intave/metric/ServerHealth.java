package de.jpx3.intave.metric;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.math.MathHelper;
import org.bukkit.Bukkit;
import org.bukkit.Server;

import java.lang.reflect.Field;

public final class ServerHealth {
  private static double[] tpsAccess;
  private static boolean liveTpsArray;

  public static void setup() {
    liveTpsArray = false;
    if (Tasks.isFoliaServer()) {
      tpsAccess = new double[]{20, 20, 20};
      return;
    }
    try {
      Server server = Bukkit.getServer();
      Field consoleField = server.getClass().getDeclaredField("console");
      consoleField.setAccessible(true);
      Object minecraftServer = consoleField.get(server);
      Field recentTps = minecraftServer.getClass().getSuperclass().getDeclaredField("recentTps");
      recentTps.setAccessible(true);
      tpsAccess = (double[]) recentTps.get(minecraftServer);
      liveTpsArray = true;
    } catch (IllegalAccessException | NoSuchFieldException exception) {
      try {
        tpsAccess = readServerTps();
        return;
      } catch (Exception exception1) {
        IntaveLogger.report("Failed to access the server TPS field", exception);
        IntaveLogger.report("Failed to read TPS using the server API", exception1);
      }
      tpsAccess = new double[]{20, 20, 20};
    }
  }

  private static double[] readServerTps() throws ReflectiveOperationException {
    Server server = Bukkit.getServer();
    return (double[]) server.getClass().getMethod("getTPS").invoke(server);
  }

  /** Report only measured TPS. Some servers return a copy from getTPS() at setup. */
  public static double measuredOneMinuteTps() {
    if (Tasks.isFoliaServer()) return -1;
    try {
      double[] recent = liveTpsArray ? tpsAccess : readServerTps();
      return recent != null && recent.length > 0 && Double.isFinite(recent[0]) ? recent[0] : -1;
    } catch (ReflectiveOperationException | SecurityException unavailable) {
      return -1;
    }
  }

  public static double[] recentTickAverage() {
    return tpsAccess;
  }

  public static String stringFormattedTick() {
    return MathHelper.formatDouble(tpsAccess[1], 5);
  }
}
