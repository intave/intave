package de.jpx3.intave.block.variant.convert;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.block.variant.Setting;
import de.jpx3.intave.block.variant.Settings;
import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import net.minecraft.server.v1_8_R3.BlockStateBoolean;
import net.minecraft.server.v1_8_R3.BlockStateEnum;
import net.minecraft.server.v1_8_R3.BlockStateInteger;
import net.minecraft.server.v1_8_R3.IBlockData;
import net.minecraft.server.v1_8_R3.IBlockState;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IntSummaryStatistics;
import java.util.Map;

@PatchyAutoTranslation
final class v8ConversionBridge implements ConversionBridge {
  @Override
  @PatchyAutoTranslation
  public Map<Setting<?>, Comparable<?>> settingsOf(Object blockData) {
    IBlockData data = (IBlockData) blockData;
    // P() returns the existing definition. getStateList() rebuilds every possible state.
    Collection<IBlockState> states = data.getBlock().P().d();
    if (states.isEmpty()) {
      return Collections.emptyMap();
    }
    Map<Setting<?>, Comparable<?>> configuration = new HashMap<>();
    try {
      for (IBlockState<?> state : states) {
        Setting<?> setting = SettingCache.computeSettingIfAbsent(state, this::convertSetting);
        configuration.put(setting, convertEnumToIndexIfPresent(data.get(state)));
      }
    } catch (Exception exception) {
      IntaveLogger.report("Failed to convert legacy block properties", exception);
    }
    return configuration;
  }

  @PatchyAutoTranslation
  public Setting<?> convertSetting(Object blockState) {
    IBlockState<?> state = (IBlockState<?>) blockState;
    String name = state.a();
    if (state instanceof BlockStateInteger) {
      BlockStateInteger blockStateInteger = (BlockStateInteger) state;
      Collection<Integer> values = blockStateInteger.c();
      IntSummaryStatistics statistics = values.stream().mapToInt(value -> value).summaryStatistics();
      return Settings.integerSetting(name, statistics.getMin(), statistics.getMax());
    } else if (state instanceof BlockStateBoolean) {
      return Settings.booleanSetting(name);
    } else if (state instanceof BlockStateEnum) {
      return Settings.enumSetting(name, state.b(), state.c());
    }
    throw new IllegalStateException("Unknown block state " + state + " (" + name + ")");
  }

  @PatchyAutoTranslation
  private static Comparable<?> convertEnumToIndexIfPresent(Comparable<?> initial) {
    if (initial.getClass().isEnum()) {
      return ((Enum<?>) initial).name();
    }
    return initial;
  }
}
