package de.jpx3.intave.resource;

import de.jpx3.intave.IntaveLogger;

import java.io.*;
import java.nio.file.Files;

import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.TRUNCATE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

final class FileResource implements Resource {
  private final File file;

  public FileResource(File file) {
    this.file = file;
  }

  @Override
  public boolean available() {
    return file.exists() && file.length() != 0;
  }

  @Override
  public long lastModified() {
    return file.lastModified();
  }

  @Override
  public void write(InputStream inputStream) {
    try {
      File file = new File(this.file.getAbsolutePath() + ".tmp");
      if (!file.exists()) {
        if (!file.createNewFile()) {
          throw new IllegalStateException("Unable to create file " + file + ", exists: " + file.exists());
        }
      }
      file.setReadable(true);
      file.setWritable(true);
      file.setExecutable(false);
      try (OutputStream output = Files.newOutputStream(file.toPath())) {
        byte[] buf = new byte[1024 * 2];
        int i;
        while ((i = inputStream.read(buf)) != -1) {
          output.write(buf, 0, i);
        }
        inputStream.close();
      }
      Files.move(file.toPath(), this.file.toPath(), REPLACE_EXISTING);
    } catch (IOException exception) {
      IntaveLogger.report("Failed to write a resource file", exception);
    }
  }

  @Override
  public OutputStream writeStream() {
    try {
      File tempFile = new File(this.file.getAbsolutePath() + ".tmp");
      if (!tempFile.exists()) {
        if (!tempFile.createNewFile()) {
          throw new IllegalStateException("Unable to create tempFile " + tempFile + ", exists: " + tempFile.exists());
        }
      }
      tempFile.setReadable(true);
      tempFile.setWritable(true);
      tempFile.setExecutable(false);
      OutputStream outputStream = Files.newOutputStream(tempFile.toPath(), WRITE, TRUNCATE_EXISTING);
      outputStream = new BufferedOutputStream(outputStream, 1024 * 5);
      outputStream = Resources.subscribeToClose(outputStream, () -> {
        try {
          Files.move(tempFile.toPath(), this.file.toPath(), REPLACE_EXISTING);
        } catch (IOException exception) {
          throw new IllegalStateException(exception);
        }
      });
      return outputStream;
    } catch (IOException exception) {
      throw new IllegalStateException(exception);
    }
  }

  @Override
  public boolean writeStreamSupported() {
    return true;
  }

  @Override
  public InputStream read() {
    try {
      if (!available()) {
        return new ByteArrayInputStream(new byte[0]);
      }
//      ByteArrayOutputStream inputBytes = new ByteArrayOutputStream();
//      byte[] buf = new byte[4096];
//      int i;
//      while ((i = inputStream.read(buf)) != -1) {
//        inputBytes.write(buf, 0, i);
//      }
//      inputStream.close();
//      return new ByteArrayInputStream(inputBytes.toByteArray());
      return Files.newInputStream(file.toPath());
    } catch (IOException exception) {
      return new ByteArrayInputStream(new byte[0]);
    }
  }

  @Override
  public void delete() {
    file.delete();
  }
}
