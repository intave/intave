package de.jpx3.intave.resource;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ResourceRegistry {
  private static final Map<String, Resource> registeredResources = new ConcurrentHashMap<>();

  public static void registerResource(String name, Resource resource) {
    registeredResources.put(name, resource);
  }

  public static Map<String, Resource> registeredResources() {
    return registeredResources;
  }
}
