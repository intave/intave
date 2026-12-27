package de.jpx3.intave.klass.rewrite;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.library.asm.ClassReader;
import de.jpx3.intave.resource.Resources;
import org.bukkit.Bukkit;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static de.jpx3.classloader.ClassLoader.classLoad;
import static de.jpx3.classloader.ClassLoader.classLoaded;

public final class PatchyLoadingInjector {
  private PatchyLoadingInjector() {
  }

  @SuppressWarnings("unchecked")
  public static <T> Class<T> loadPatchedClass(String className) {
    className = className.replace('/', '.');
    try {
      if (!classLoaded(className)) {
        PatchyTranslator translator = new PatchyTranslator(Bukkit.getServer().getClass().getPackage().getName());
        classLoad(translator.translateClass(readClass(className)));
      }
      return (Class<T>) Class.forName(className);
    } catch (ClassNotFoundException exception) {
      IntaveLogger.report("Failed to load patched class " + className, exception);
      return null;
    } catch (Exception | LinkageError exception) {
      throw new IllegalStateException("Failed to load class " + className, exception);
    }
  }

  private static ClassReader readClass(String className) throws IOException, URISyntaxException {
    String path = className.replace('.', '/') + ".class";
    try (InputStream input = Resources.resourceFromJar(path).read()) {
      if (input != null) {
        return new ClassReader(input);
      }
    }

    // Some server class loaders hide class files from resource lookups.
    File jar = new File(PatchyLoadingInjector.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    try (ZipInputStream zip = new ZipInputStream(Resources.resourceFromFile(jar).read())) {
      ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null) {
        if (path.equals(entry.getName())) {
          return new ClassReader(zip);
        }
      }
    }
    throw new IOException("Unable to locate " + path);
  }
}
