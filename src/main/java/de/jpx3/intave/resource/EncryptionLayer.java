package de.jpx3.intave.resource;

import de.jpx3.intave.IntaveLogger;

import javax.crypto.Cipher;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Random;
import java.util.function.Supplier;

import static java.nio.charset.StandardCharsets.UTF_8;

final class EncryptionLayer implements Resource {
  static final String STATE_PASSWORD = "adXUOhsZW7H5m4dlOyrNV7ZvHBBB071Sy2jCiuUZ91QMAcYyexjxwDQmXL1LR1nV";
  private static final int IV_LENGTH = 12;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final Resource target;
  private final String password;

  static EncryptionLayer forCache(Resource target, long quarter) {
    return new EncryptionLayer(target, cachePassword(quarter));
  }

  EncryptionLayer(Resource target, String password) {
    this.target = target;
    this.password = password;
  }

  @Override
  public boolean available() {
    return target.available();
  }

  @Override
  public long lastModified() {
    return target.lastModified();
  }

  @Override
  public void write(InputStream inputStream) {
    try (InputStream input = inputStream) {
      ByteArrayOutputStream encrypted = new ByteArrayOutputStream();
      try (OutputStream output = encrypt(() -> encrypted)) {
        byte[] buffer = new byte[4096];
        int read;
        while ((read = input.read(buffer)) != -1) {
          output.write(buffer, 0, read);
        }
      }
      target.write(encrypted.toByteArray());
    } catch (Exception exception) {
      IntaveLogger.report("Failed to encrypt and write a resource", exception);
    }
  }

  @Override
  public OutputStream writeStream() {
    if (!writeStreamSupported()) {
      throw new UnsupportedOperationException();
    }
    try {
      return encrypt(target::writeStream);
    } catch (Exception exception) {
      IntaveLogger.report("Failed to open an encrypted resource stream", exception);
      return new ByteArrayOutputStream();
    }
  }

  private OutputStream encrypt(Supplier<OutputStream> open) throws GeneralSecurityException, IOException {
    byte[] iv = new byte[IV_LENGTH];
    RANDOM.nextBytes(iv);
    Cipher cipher = cipher(Cipher.ENCRYPT_MODE, iv);
    OutputStream output = open.get();
    try {
      output.write(ByteBuffer.allocate(Integer.BYTES + iv.length).putInt(iv.length).put(iv).array());
      return new CipherOutputStream(output, cipher);
    } catch (IOException | RuntimeException exception) {
      output.close();
      throw exception;
    }
  }

  @Override
  public InputStream read() {
    try {
      byte[] encrypted = target.readAll();
      if (encrypted.length == 0) {
        return new ByteArrayInputStream(encrypted);
      }
      ByteBuffer buffer = ByteBuffer.wrap(encrypted);
      if (buffer.getInt() != IV_LENGTH) {
        throw new IOException("Invalid resource IV length");
      }
      byte[] iv = new byte[IV_LENGTH];
      buffer.get(iv);
      Cipher cipher = cipher(Cipher.DECRYPT_MODE, iv);
      return new ByteArrayInputStream(cipher.doFinal(encrypted, buffer.position(), buffer.remaining()));
    } catch (Exception exception) {
      IntaveLogger.report("Failed to decrypt a resource", exception);
      return new ByteArrayInputStream(new byte[0]);
    }
  }

  private Cipher cipher(int mode, byte[] iv) throws GeneralSecurityException {
    PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), iv, 65536, 128);
    SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
    byte[] key = factory.generateSecret(spec).getEncoded();
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
    return cipher;
  }

  private static String cachePassword(long quarter) {
    Random random = new Random(quarter);
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException(exception);
    }
    byte[] bytes = String.valueOf(quarter).getBytes(UTF_8);
    shuffle(bytes, random);
    digest.update(bytes);
    for (int i = 0; i < bytes.length; i++) {
      digest.update((byte) random.nextInt());
    }
    StringBuilder hex = new StringBuilder();
    for (byte b : digest.digest()) {
      hex.append(String.format("%02x", b));
    }
    byte[] quarterHash = hex.toString().getBytes(UTF_8);
    byte[] password = STATE_PASSWORD.getBytes(UTF_8);
    for (int i = 0; i < password.length; i++) {
      password[i] ^= quarterHash[i % quarterHash.length];
    }
    shuffle(password, random);
    return new String(password, UTF_8);
  }

  private static void shuffle(byte[] bytes, Random random) {
    for (int i = 0; i < bytes.length; i++) {
      int index = random.nextInt(bytes.length);
      byte temp = bytes[i];
      bytes[i] = bytes[index];
      bytes[index] = temp;
    }
  }

  @Override
  public boolean writeStreamSupported() {
    return target.writeStreamSupported();
  }

  @Override
  public void delete() {
    target.delete();
  }
}
