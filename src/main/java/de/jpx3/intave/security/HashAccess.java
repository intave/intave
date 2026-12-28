package de.jpx3.intave.security;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.resource.Resources;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class HashAccess {
  @Nullable
  public static String hashOf(File file) {
    if (!file.isFile()) {
      return null;
    }
    long expectedSize = file.length();
    try (InputStream input = Resources.resourceFromFile(file).read()) {
      return sha256(input, expectedSize);
    } catch (NoSuchAlgorithmException | IOException exception) {
      IntaveLogger.report("Failed to compute a file checksum", exception);
      return null;
    }
  }

  public static String readHashFromStream(InputStream inputStream) {
    try (InputStream input = inputStream) {
      return sha256(input, -1);
    } catch (NoSuchAlgorithmException | IOException exception) {
      IntaveLogger.report("Failed to compute a stream checksum", exception);
      return "~invalid";
    }
  }

  private static String sha256(InputStream input, long expectedSize) throws IOException, NoSuchAlgorithmException {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    byte[] buffer = new byte[8192];
    long size = 0;
    int read;
    while ((read = input.read(buffer)) != -1) {
      digest.update(buffer, 0, read);
      size += read;
    }
    // FileResource returns an empty stream when the file cannot be opened.
    if (expectedSize >= 0 && size != expectedSize) {
      throw new IOException("Expected " + expectedSize + " bytes but read " + size);
    }
    StringBuilder hex = new StringBuilder(64);
    for (byte value : digest.digest()) {
      hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
      hex.append(Character.forDigit(value & 0xf, 16));
    }
    return hex.toString();
  }
}
