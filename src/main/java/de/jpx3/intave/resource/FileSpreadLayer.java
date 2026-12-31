package de.jpx3.intave.resource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

final class FileSpreadLayer implements Resource {
  private final Resource targetResource;
  private final Resource[] spread;

  public FileSpreadLayer(File targetFile, Function<? super File, ? extends Resource> fileToResource, int spreadAmount) {
    this.targetResource = fileToResource.apply(targetFile);
    this.spread = new Resource[spreadAmount];
    boolean repairMissing = targetResource.available();
    for (int i = 0; i < spread.length; i++) {
      File copy = new File(targetFile + letterFrom(i));
      spread[i] = fileToResource.apply(copy);
      if (repairMissing && copy.length() == 0) {
        spread[i].write(targetResource.read());
      }
    }
  }

  private String letterFrom(int i) {
    return String.valueOf((char) (i + 'a'));
  }

  @Override
  public boolean available() {
    return targetResource.available() && Arrays.stream(spread).anyMatch(Resource::available);
  }

  @Override
  public long lastModified() {
    return targetResource.lastModified();
  }

  @Override
  public void write(InputStream inputStream) {
    targetResource.write(inputStream);
    copyMainToSpread();
  }

  @Override
  public OutputStream writeStream() {
    if (!writeStreamSupported()) {
      throw new UnsupportedOperationException("Write stream is not supported for this resource");
    }
    return Resources.subscribeToClose(targetResource.writeStream(), this::copyMainToSpread);
  }

  @Override
  public boolean writeStreamSupported() {
    return targetResource.writeStreamSupported();
  }

  private void copyMainToSpread() {
    try {
      byte[] contents = targetResource.readAll();
      for (Resource resource : spread) {
        resource.write(contents);
      }
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    }
  }

  @Override
  public InputStream read() {
    int attemptsRemaining = 1000;
    while (available() && attemptsRemaining-- > 0) {
      int random = ThreadLocalRandom.current().nextInt(0, spread.length);
      Resource spreadResource = spread[random];
      if (spreadResource.available()) {
        return spreadResource.read();
      }
      if (attemptsRemaining < 100) {
        try {
          Thread.sleep(ThreadLocalRandom.current().nextInt(5, 10));
        } catch (InterruptedException ignored) {}
      }
    }
    return targetResource.read();
  }

  @Override
  public void delete() {
    targetResource.delete();
    for (Resource resource : spread) {
      resource.delete();
    }
  }
}
