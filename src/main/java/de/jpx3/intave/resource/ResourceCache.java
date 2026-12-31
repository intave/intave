package de.jpx3.intave.resource;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

final class ResourceCache implements Resource {
  private final Resource cache, source;
  private final long expireDuration;

  public ResourceCache(Resource cache, Resource source, long expireDuration) {
    this.cache = cache;
    this.source = source;
    this.expireDuration = expireDuration;
  }

  @Override
  public boolean available() {
    return cache.available();
  }

  @Override
  public long lastModified() {
    return cache.lastModified();
  }

  @Override
  public void write(InputStream inputStream) {
    throw new UnsupportedOperationException();
  }

  @Override
  public InputStream read() {
    if (badCache()) {
      return reloadCache();
    }
    return cache.read();
  }

  private synchronized InputStream reloadCache() {
    if (!badCache()) {
      return cache.read();
    }
    // RetryReadLayer owns the retry budget. Never replace cached data with an empty response.
    byte[] bytes;
    try {
      bytes = source.readAll();
    } catch (Exception exception) {
      return cache.read();
    }
    if (bytes.length == 0) {
      return cache.read();
    }
    cache.write(bytes);
    return new ByteArrayInputStream(bytes);
  }

  private boolean badCache() {
    boolean cacheExists = cache.available();
    boolean cacheOutdated = System.currentTimeMillis() - cache.lastModified() > expireDuration;
    return !cacheExists || cacheOutdated;
  }

  @Override
  public void delete() {
    cache.delete();
  }
}
