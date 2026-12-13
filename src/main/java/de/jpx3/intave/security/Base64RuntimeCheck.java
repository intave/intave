/*
 * Copyright 2026 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.security;

import com.sun.management.HotSpotDiagnosticMXBean;

import java.io.BufferedReader;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Base64RuntimeCheck {
  private static final Pattern RELEASE = Pattern.compile(
    "([1-9][0-9]*(?:\\.(?:0|[1-9][0-9]*))*)(?:-([a-zA-Z0-9]+))?(?:\\+[0-9]*)?(?:-[-.a-zA-Z0-9]+)?");

  private Base64RuntimeCheck() {}

  public static void main(String[] args) {
    check(Logger.getLogger(Base64RuntimeCheck.class.getName()));
  }

  public static void check(Logger logger) {
    String version = System.getProperty("java.runtime.version", System.getProperty("java.version", ""));
    String arch = System.getProperty("os.arch");
    if (!("amd64".equalsIgnoreCase(arch) || "x86_64".equalsIgnoreCase(arch))
      || System.getProperty("java.vm.name", "").contains("OpenJ9") || !affectedRelease(version)) {
      return;
    }

    try {
      HotSpotDiagnosticMXBean vm = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
      if (vm == null || !"true".equals(vm.getVMOption("UseBASE64Intrinsics").getValue())
        || Integer.parseInt(vm.getVMOption("UseAVX").getValue()) < 3
        || !"true".equals(vm.getVMOption("UseCompiler").getValue())) {
        return;
      }
    } catch (IllegalArgumentException | SecurityException | UnsupportedOperationException | LinkageError unavailable) {
      logger.warning("Could not read the JVM settings for CVE-2026-114938. Check Java " + version
        + " against your vendor's Base64 security advisory.");
      return;
    }

    if (System.getProperty("os.name", "").equalsIgnoreCase("Linux") && linuxCpuLacksRequiredFeatures()) {
      return;
    }
    logger.warning("*** SECURITY ALERT  CVE-2026-114938  JAVA BASE64 DECODER ***");
    logger.warning("Java " + version + " may allow remote code execution on AVX-512 VBMI hardware.");
    logger.warning("Install your vendor's patched Java runtime and restart the server."
      + " Until then, restart with -XX:-UseBASE64Intrinsics.");
  }

  // Compare release numbers separately from vendor build numbers and suffixes.
  // Fixed releases: https://adoptium.net/news/2026/11/temurin-november-2026-cspu-java4shell
  static boolean affectedRelease(String version) {
    if (version.startsWith("1.")) {
      return version.startsWith("1.8.0_511-perf");
    }
    Matcher match = RELEASE.matcher(version);
    if (!match.matches()) {
      return false;
    }
    String[] parts = match.group(1).split("\\.");
    int[] release = new int[parts.length];
    try {
      for (int i = 0; i < parts.length; i++) {
        release[i] = Integer.parseInt(parts[i]);
      }
    } catch (NumberFormatException invalidVersion) {
      return false;
    }
    boolean prerelease = match.group(2) != null;
    int feature = release[0];
    switch (feature) {
      case 17:
        return !before(release, prerelease, 17, 0, 6) && before(release, prerelease, 17, 0, 21, 1);
      case 21:
        return before(release, prerelease, 21, 0, 13, 1);
      case 25:
        return before(release, prerelease, 25, 0, 5, 1);
      case 27:
        return before(release, prerelease, 27, 0, 1, 1);
      default:
        return feature >= 18 && feature <= 26;
    }
  }

  private static boolean before(int[] release, boolean prerelease, int... boundary) {
    for (int i = 0; i < Math.min(release.length, boundary.length); i++) {
      if (release[i] != boundary[i]) {
        return release[i] < boundary[i];
      }
    }
    if (release.length != boundary.length) {
      return release.length < boundary.length;
    }
    return prerelease;
  }

  private static boolean linuxCpuLacksRequiredFeatures() {
    try (BufferedReader cpuInfo = Files.newBufferedReader(Paths.get("/proc/cpuinfo"), StandardCharsets.UTF_8)) {
      boolean foundFlags = false;
      String line;
      while ((line = cpuInfo.readLine()) != null) {
        int colon = line.indexOf(':');
        if (colon > 0 && line.substring(0, colon).trim().equals("flags")) {
          foundFlags = true;
          if (hasRequiredFeatures(line.substring(colon + 1))) {
            return false;
          }
        }
      }
      return foundFlags;
    } catch (IOException | SecurityException unavailable) {
      // Sandboxed servers may lack procfs. Keep the hardware qualification in the warning.
      return false;
    }
  }

  static boolean hasRequiredFeatures(String flags) {
    List<String> features = Arrays.asList(flags.trim().split("\\s+"));
    return features.containsAll(Arrays.asList("avx512f", "avx512bw", "avx512vbmi", "bmi2"));
  }
}
