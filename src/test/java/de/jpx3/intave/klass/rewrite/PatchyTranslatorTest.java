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

package de.jpx3.intave.klass.rewrite;

import de.jpx3.intave.library.asm.ClassReader;
import de.jpx3.intave.library.asm.ClassWriter;
import de.jpx3.intave.library.asm.Handle;
import de.jpx3.intave.library.asm.MethodVisitor;
import de.jpx3.intave.library.asm.Opcodes;
import de.jpx3.intave.library.asm.Type;
import de.jpx3.intave.library.asm.TypeReference;
import de.jpx3.intave.library.asm.tree.ClassNode;
import de.jpx3.intave.library.asm.tree.FieldInsnNode;
import de.jpx3.intave.library.asm.tree.LdcInsnNode;
import de.jpx3.intave.library.asm.tree.MethodInsnNode;
import de.jpx3.intave.library.asm.tree.MethodNode;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PatchyTranslatorTest {
  private static final String CRAFT_WORLD = "org/bukkit/craftbukkit/v1_8_R3/CraftWorld";
  private static final String TELEPORT_FLAGS = "net/minecraft/server/v1_8_R3/PacketPlayOutPosition$EnumPlayerTeleportFlags";
  private static final String LIVING_ENTITY = "net/minecraft/server/v1_8_R3/EntityLiving";
  private static final String UNPACK_DESCRIPTOR = "(I)Ljava/util/Set;";
  private static final String DESCRIPTOR = "([[L" + CRAFT_WORLD + ";)Ljava/lang/Class;";

  @Test
  void translatesOnlyMarkedMethodsAndOptedInDescriptors() {
    ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
    writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "Example", null, CRAFT_WORLD, null);
    addMethod(writer, "unchanged", false, true);
    addMethod(writer, "bodyOnly", true, false);
    addMethod(writer, "bodyAndParameters", true, true);
    writer.visitEnd();

    PatchyTranslator translator = new PatchyTranslator("org.bukkit.craftbukkit");
    ClassNode result = translate(translator, writer.toByteArray());
    String unversioned = "org/bukkit/craftbukkit/CraftWorld";
    assertEquals(unversioned, result.superName);
    assertMethod(result.methods.get(0), CRAFT_WORLD, DESCRIPTOR);
    assertMethod(result.methods.get(1), unversioned, DESCRIPTOR);
    assertMethod(result.methods.get(2), unversioned, DESCRIPTOR.replace(CRAFT_WORLD, unversioned));
  }

  private static void addMethod(ClassWriter writer, String name, boolean translate, boolean parameters) {
    MethodVisitor method = writer.visitMethod(Opcodes.ACC_STATIC, name, DESCRIPTOR, null, null);
    if (translate) {
      int target = TypeReference.newTypeReference(TypeReference.METHOD_RETURN).getValue();
      method.visitTypeAnnotation(target, null, Type.getDescriptor(PatchyAutoTranslation.class), true).visitEnd();
    }
    if (parameters) {
      method.visitAnnotation(Type.getDescriptor(PatchyTranslateParameters.class), true).visitEnd();
    }
    method.visitCode();
    method.visitLdcInsn(Type.getObjectType(CRAFT_WORLD));
    method.visitInsn(Opcodes.ARETURN);
    method.visitMaxs(0, 0);
    method.visitEnd();
  }

  private static void assertMethod(MethodNode method, String className, String descriptor) {
    assertEquals(descriptor, method.desc, method.name);
    assertEquals(Type.getObjectType(className), ((LdcInsnNode) method.instructions.getFirst()).cst, method.name);
  }

  @Test
  void mapsTeleportFlagCallsAndDamageCooldownFields() throws Exception {
    Field currentVersion = MinecraftVersion.class.getDeclaredField("currentVersion");
    currentVersion.setAccessible(true);
    Object previousVersion = currentVersion.get(null);
    try {
      MinecraftVersion.setCurrent(MinecraftVersions.VER1_20_3);
      PatchyTranslator translator = new PatchyTranslator("org.bukkit.craftbukkit.v1_20_R3");
      assertEquals("org/bukkit/craftbukkit/v1_20_R3/CraftWorld", translator.map(CRAFT_WORLD));
      MethodNode method = translate(translator, nativeAccess()).methods.getFirst();
      assertEquals("(Lnet/minecraft/world/entity/EntityLiving;I)V", method.desc);
      var calls = instructions(method, MethodInsnNode.class);
      assertEquals(1, calls.size());
      assertEquals("net/minecraft/world/entity/RelativeMovement", calls.getFirst().owner);
      assertEquals("a", calls.getFirst().name);
      var fields = instructions(method, FieldInsnNode.class);
      assertEquals(1, fields.size());
      assertEquals("net/minecraft/world/entity/EntityLiving", fields.getFirst().owner);
      assertEquals("aR", fields.getFirst().name);

      Handle unpack = new Handle(Opcodes.H_INVOKESTATIC, TELEPORT_FLAGS, "unpack", UNPACK_DESCRIPTOR, false);
      Handle cooldown = new Handle(Opcodes.H_GETFIELD, LIVING_ENTITY, "maxNoDamageTicks", "I", false);
      assertEquals(new Handle(Opcodes.H_INVOKESTATIC, "net/minecraft/world/entity/RelativeMovement", "a", UNPACK_DESCRIPTOR, false),
        translator.mapValue(unpack));
      assertEquals(new Handle(Opcodes.H_GETFIELD, "net/minecraft/world/entity/EntityLiving", "aR", "I", false),
        translator.mapValue(cooldown));
    } finally {
      currentVersion.set(null, previousVersion);
    }
  }

  private static byte[] nativeAccess() {
    ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
    writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "NativeAccess", null, "java/lang/Object", null);
    String descriptor = "(L" + LIVING_ENTITY + ";I)V";
    MethodVisitor method = writer.visitMethod(Opcodes.ACC_STATIC, "read", descriptor, null, null);
    method.visitAnnotation(Type.getDescriptor(PatchyAutoTranslation.class), true).visitEnd();
    method.visitAnnotation(Type.getDescriptor(PatchyTranslateParameters.class), true).visitEnd();
    method.visitCode();
    method.visitVarInsn(Opcodes.ILOAD, 1);
    method.visitMethodInsn(Opcodes.INVOKESTATIC, TELEPORT_FLAGS, "unpack", UNPACK_DESCRIPTOR, false);
    method.visitInsn(Opcodes.POP);
    method.visitVarInsn(Opcodes.ALOAD, 0);
    method.visitFieldInsn(Opcodes.GETFIELD, LIVING_ENTITY, "maxNoDamageTicks", "I");
    method.visitInsn(Opcodes.POP);
    method.visitInsn(Opcodes.RETURN);
    method.visitMaxs(0, 0);
    method.visitEnd();
    writer.visitEnd();
    return writer.toByteArray();
  }

  private static <T> List<T> instructions(MethodNode method, Class<T> type) {
    return Arrays.stream(method.instructions.toArray())
      .filter(type::isInstance)
      .map(type::cast)
      .toList();
  }

  private static ClassNode translate(PatchyTranslator translator, byte[] bytes) {
    ClassNode result = new ClassNode();
    new ClassReader(translator.translateClass(new ClassReader(bytes))).accept(result, 0);
    return result;
  }
}
