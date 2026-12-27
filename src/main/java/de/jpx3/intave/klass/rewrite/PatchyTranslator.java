package de.jpx3.intave.klass.rewrite;

import de.jpx3.intave.klass.locate.Locate;
import de.jpx3.intave.library.asm.ClassReader;
import de.jpx3.intave.library.asm.ClassWriter;
import de.jpx3.intave.library.asm.Handle;
import de.jpx3.intave.library.asm.Type;
import de.jpx3.intave.library.asm.commons.Remapper;
import de.jpx3.intave.library.asm.tree.AbstractInsnNode;
import de.jpx3.intave.library.asm.tree.AnnotationNode;
import de.jpx3.intave.library.asm.tree.ClassNode;
import de.jpx3.intave.library.asm.tree.FieldInsnNode;
import de.jpx3.intave.library.asm.tree.InvokeDynamicInsnNode;
import de.jpx3.intave.library.asm.tree.LdcInsnNode;
import de.jpx3.intave.library.asm.tree.MethodInsnNode;
import de.jpx3.intave.library.asm.tree.MethodNode;
import de.jpx3.intave.library.asm.tree.TypeInsnNode;

import java.util.List;

final class PatchyTranslator extends Remapper {
  private static final String AUTO_TRANSLATION = Type.getDescriptor(PatchyAutoTranslation.class);
  private static final String TRANSLATE_PARAMETERS = Type.getDescriptor(PatchyTranslateParameters.class);
  private static final String CRAFTBUKKIT = "org/bukkit/craftbukkit";
  private final String craftBukkitPackage;

  PatchyTranslator(String serverPackage) {
    String packageName = serverPackage.replace('.', '/');
    this.craftBukkitPackage = packageName.startsWith(CRAFTBUKKIT + "/v") ? packageName : CRAFTBUKKIT;
  }

  byte[] translateClass(ClassReader reader) {
    ClassNode node = new ClassNode();
    reader.accept(node, ClassReader.SKIP_FRAMES);
    node.superName = mapType(node.superName);
    node.interfaces.replaceAll(this::mapType);
    for (MethodNode method : node.methods) {
      if (!hasAnnotation(method, AUTO_TRANSLATION)) {
        continue;
      }
      if (hasAnnotation(method, TRANSLATE_PARAMETERS)) {
        method.signature = null;
        method.desc = mapMethodDesc(method.desc);
      }
      for (AbstractInsnNode instruction : method.instructions) {
        translateInstruction(instruction);
      }
      method.localVariables = null;
    }
    ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
    node.accept(writer);
    return writer.toByteArray();
  }

  private static boolean hasAnnotation(MethodNode method, String descriptor) {
    return hasAnnotation(method.visibleAnnotations, descriptor) || hasAnnotation(method.visibleTypeAnnotations, descriptor);
  }

  private static boolean hasAnnotation(List<? extends AnnotationNode> annotations, String descriptor) {
    if (annotations != null) {
      for (AnnotationNode annotation : annotations) {
        if (descriptor.equals(annotation.desc)) {
          return true;
        }
      }
    }
    return false;
  }

  private void translateInstruction(AbstractInsnNode instruction) {
    if (instruction instanceof MethodInsnNode) {
      MethodInsnNode method = (MethodInsnNode) instruction;
      String name = mapMethodName(method.owner, method.name, method.desc);
      method.desc = mapCallDescriptor(method.owner, method.name, method.desc);
      method.owner = mapType(method.owner);
      method.name = name;
    } else if (instruction instanceof FieldInsnNode) {
      FieldInsnNode field = (FieldInsnNode) instruction;
      field.name = Locate.patchyFieldCovert(field.owner, field.name);
      field.desc = mapDesc(field.desc);
      field.owner = mapType(field.owner);
    } else if (instruction instanceof TypeInsnNode) {
      TypeInsnNode type = (TypeInsnNode) instruction;
      type.desc = mapType(type.desc);
    } else if (instruction instanceof LdcInsnNode) {
      LdcInsnNode constant = (LdcInsnNode) instruction;
      constant.cst = mapValue(constant.cst);
    } else if (instruction instanceof InvokeDynamicInsnNode) {
      InvokeDynamicInsnNode call = (InvokeDynamicInsnNode) instruction;
      call.desc = mapMethodDesc(call.desc);
      for (int i = 0; i < call.bsmArgs.length; i++) {
        call.bsmArgs[i] = mapValue(call.bsmArgs[i]);
      }
    }
  }

  @Override
  public Object mapValue(Object value) {
    if (!(value instanceof Handle)) {
      return super.mapValue(value);
    }
    Handle handle = (Handle) value;
    String owner = handle.getOwner();
    String name = handle.getName();
    String descriptor = handle.getDesc();
    if (!descriptor.startsWith("(")) {
      return new Handle(handle.getTag(), mapType(owner),
        Locate.patchyFieldCovert(owner, name), mapDesc(descriptor), handle.isInterface());
    }
    return new Handle(handle.getTag(), mapType(owner),
      mapMethodName(owner, name, descriptor), mapCallDescriptor(owner, name, descriptor), handle.isInterface());
  }

  @Override
  public String mapMethodName(String owner, String name, String descriptor) {
    if (!owner.startsWith("net/minecraft/")) {
      return name;
    }
    return Locate.patchyMethodCovert(owner, name, mapMethodDesc(descriptor));
  }

  private String mapCallDescriptor(String owner, String name, String descriptor) {
    return mapMethodDesc(Locate.patchyDescConvert(owner, name, descriptor));
  }

  @Override
  public String map(String internalName) {
    if (internalName.startsWith(CRAFTBUKKIT + "/v")) {
      int endOfVersion = internalName.indexOf('/', CRAFTBUKKIT.length() + 1);
      if (endOfVersion >= 0) {
        return craftBukkitPackage + internalName.substring(endOfVersion);
      }
    }
    return internalName.startsWith("net/minecraft/") ? Locate.patchyConvert(internalName) : internalName;
  }
}
