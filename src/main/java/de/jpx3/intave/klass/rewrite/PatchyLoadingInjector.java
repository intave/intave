package de.jpx3.intave.klass.rewrite;

import de.jpx3.intave.IntaveLogger;

import java.io.*;
import java.net.URISyntaxException;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static de.jpx3.classloader.ClassLoader.classLoad;
import static de.jpx3.classloader.ClassLoader.classLoaded;

public final class PatchyLoadingInjector {
  public static <T> Class<T> loadUnloadedClassPatched(ClassLoader classLoader, String className) {
    if (className.isEmpty()) {
      return null;
    }
    className = className.replace("/", ".");
    byte[] classBytes = new byte[0];
    try {
      if (!classLoaded((className))) {
        classBytes = classBytesOf(classLoader, className);
        classBytes = PatchyTranslator.translateClass(classBytes);
        classLoad(classBytes);
      }
      return classByName(className);
    } catch (Error | Exception exception) {
      if (classBytes.length > 0) {
        try {
          File dumpFile = File.createTempFile("intave-patchy-" + className, ".class");
          FileOutputStream fileOutputStream = new FileOutputStream(dumpFile);
          fileOutputStream.write(classBytes);
          fileOutputStream.close();
          System.out.println("Dumped class bytes to " + dumpFile.getAbsolutePath());
        } catch (IOException exception2) {
          IntaveLogger.report("Failed to dump patched class bytes", exception2);
        }
      }
      throw new IllegalStateException("Failed to load class " + className, exception);
    }
  }

  private static byte[] classBytesOf(ClassLoader classLoader, String className) throws IOException {
    className = className.replace('.', '/') + ".class";
    InputStream stream = classLoader.getResourceAsStream(className);
    if (stream == null) {
      IntaveLogger.logger().printLine("Unable to resolve class bytes for class " + className + ". Performing manual load attempt..");
      String path;
      try {
        path = PatchyLoadingInjector.class.getProtectionDomain().getCodeSource().getLocation().toURI().getPath();
      } catch (URISyntaxException exception) {
        throw new IllegalStateException(exception);
      }
      return resourceFromJar(new File(path), className);
    }
    return byteArrayFrom(stream);
  }

  private static byte[] resourceFromJar(File inputFile, String fileName) {
    try {
      ZipFile zipFile = new ZipFile(inputFile);
      Enumeration<? extends ZipEntry> entries = zipFile.entries();
      while (entries.hasMoreElements()) {
        ZipEntry zipEntry = entries.nextElement();
        if (!zipEntry.isDirectory() && zipEntry.getName().equals(fileName)) {
          InputStream inputStream = zipFile.getInputStream(zipEntry);
          byte[] bytes = byteArrayFrom(inputStream);
          zipFile.close();
          return bytes;
        }
      }
      zipFile.close();
    } catch (IOException exception) {
      throw new IllegalStateException(exception);
    }
    throw new IllegalStateException("Unable to locate " + fileName);
  }

  private static byte[] byteArrayFrom(InputStream inputStream) throws IOException {
    ByteArrayOutputStream var1 = new ByteArrayOutputStream();
    copy(inputStream, var1);
    return var1.toByteArray();
  }

  private static int copy(InputStream var0, OutputStream var1) throws IOException {
    long var2 = copyLarge(var0, var1);
    return var2 > 2147483647L ? -1 : (int) var2;
  }

  private static long copyLarge(InputStream var0, OutputStream var1) throws IOException {
    return copyLarge(var0, var1, new byte[4096]);
  }

  private static long copyLarge(InputStream var0, OutputStream var1, byte[] var2) throws IOException {
    long var3 = 0L;
    int var6;
    for (; (var6 = var0.read(var2)) != -1; var3 += var6) {
      var1.write(var2, 0, var6);
    }
    return var3;
  }

//  private static void defineClass(ClassLoader classLoader, byte[] classBytes) {
//    try {
//      Method defineClass = ClassLoader.class.getDeclaredMethod("defineClass", byte[].class, int.class, int.class);
//      defineClass.setAccessible(true);
//      defineClass.invoke(classLoader, classBytes, 0, classBytes.length);
//    } catch (Exception exception) {
//      exception.printStackTrace();
//    }
//  }

  private static <T> Class<T> classByName(String className) {
    try {
      //noinspection unchecked
      return (Class<T>) Class.forName(className);
    } catch (ClassNotFoundException exception) {
      IntaveLogger.report("Failed to load patched class " + className, exception);
      return null;
    }
  }
}
