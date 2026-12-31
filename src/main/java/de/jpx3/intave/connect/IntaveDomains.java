package de.jpx3.intave.connect;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.diagnostic.StartupTimings;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;

import java.net.URL;
import java.net.URLConnection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.resource.Resources.CacheFormat.PLAIN_TEXT;

public final class IntaveDomains {
  private static final Resource DOMAIN_CACHE_RESOURCE = Resources.fileCache("domains", PLAIN_TEXT);
  private static final DomainCache CACHED = DomainCache.loadFrom(DOMAIN_CACHE_RESOURCE);
  private static final Resource BASE_DOMAIN_RESOURCE = Resources.cacheResourceChain(
    "https://raw.githubusercontent.com/intave/domains/main/base", "bdomains", TimeUnit.DAYS.toMillis(1), PLAIN_TEXT
  );
  private static final Resource SERVICE_DOMAIN_RESOURCE = Resources.cacheResourceChain(
    "https://raw.githubusercontent.com/intave/domains/main/service2", "sdomains", TimeUnit.DAYS.toMillis(1), PLAIN_TEXT
  );

  private static volatile List<String> serviceDomains = CACHED.serviceDomains();

  public static void setup() {
    if (CACHED.valid()) {
      return;
    }
    // Keep failover available during startup without waiting for every probe to time out.
    List<String> services = SERVICE_DOMAIN_RESOURCE.readLines();
    serviceDomains = CACHED.serviceDomainsWithFallbacks(services);
    Tasks.delayedNamed("Refresh domain latencies", () -> {
      StartupTimings timings = new StartupTimings();
      List<String> bases = BASE_DOMAIN_RESOURCE.readLines();
      Map<String, Long> servicePings = probe(services);
      Map<String, Long> basePings = probe(bases);
      if (!IntavePlugin.singletonInstance().isEnabled()) {
        return;
      }
      DomainCache refreshed = CACHED.refreshed(basePings, servicePings);
      refreshed.saveTo(DOMAIN_CACHE_RESOURCE);
      serviceDomains = refreshed.serviceDomains();
      timings.report(IntavePlugin.singletonInstance().logger(), "background domain refresh");
    }, 0).startAsync();
  }

  private static Map<String, Long> probe(List<String> domains) {
    Map<String, Long> latencies = new HashMap<>();
    for (String domain : domains) {
      if (!IntavePlugin.singletonInstance().isEnabled()) {
        break;
      }
      latencies.computeIfAbsent(domain, IntaveDomains::ping);
    }
    return latencies;
  }

  private static long ping(String domain) {
    String url = "https://" + domain + "/connection-test.php";
    try {
      long start = System.currentTimeMillis();
      URLConnection connection = new URL(url).openConnection();
      connection.setConnectTimeout(1600);
      connection.setReadTimeout(1600);
      connection.setRequestProperty("User-Agent", "Intave/" + IntavePlugin.fullVersion());
      connection.connect();
      Scanner scanner = new Scanner(connection.getInputStream());
      String response = scanner.nextLine();
      scanner.close();
      long end = System.currentTimeMillis();
      if (response.contains("success")) {
        return end - start;
      } else {
        return Long.MAX_VALUE;
      }
    } catch (Exception e) {
      if (IntaveControl.DEBUG) {
        System.out.println("Could not connect to " + domain + " (" + url + "): " + e.getMessage());
      }
      return Long.MAX_VALUE;
    }
  }

  public static String primaryServiceDomain() {
    return serviceDomains.get(0);
  }

  public static List<String> serviceDomains() {
    return serviceDomains;
  }

  private static void clearCaches() {
    BASE_DOMAIN_RESOURCE.delete();
    SERVICE_DOMAIN_RESOURCE.delete();
  }
}
