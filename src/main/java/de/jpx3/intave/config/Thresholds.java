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

package de.jpx3.intave.config;

import space.arim.dazzleconf.LoadResult;
import space.arim.dazzleconf.backend.DataEntry;
import space.arim.dazzleconf.backend.DataList;
import space.arim.dazzleconf.backend.DataTree;
import space.arim.dazzleconf.engine.DeserializeInput;
import space.arim.dazzleconf.engine.SerializeDeserialize;
import space.arim.dazzleconf.engine.SerializeOutput;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

public final class Thresholds {
  static final String WARN = "intave internals staffalert &c%name% &e%checkname%";
  static final String ALERT = "intave internals staffalert &c%name% &c%checkname%";
  static final String SEVERE = "intave internals staffalert &c%name% &4%checkname%";
  static final String KICK_ALERT = SEVERE + " &7(kicked)";
  static final String BAN_ALERT = SEVERE + " &7(banned)";
  static final String STORE_LOG = "intave internals storelog {player} {check} {vl}";
  static final String KICK = "$kick$";
  static final String BAN = "$ban$";

  static final SerializeDeserialize<Thresholds> CODEC = new SerializeDeserialize<Thresholds>() {
    @Override
    public LoadResult<Thresholds> deserialize(DeserializeInput input) {
      return input.requireDataTree().map(tree -> new Thresholds(tree.intoMut()));
    }

    @Override
    public void serialize(Thresholds thresholds, SerializeOutput output) {
      // DazzleConf caches the defaults. Expanding one server's commands must not change later loads.
      DataTree.Mut levels = new DataTree.Mut();
      levels.putAll(thresholds.levels);
      output.outDataTree(levels);
    }
  };

  private final DataTree.Mut levels;

  Thresholds() {
    this(new DataTree.Mut());
  }

  private Thresholds(DataTree.Mut levels) {
    this.levels = levels;
  }

  Thresholds single(int level, String command) {
    levels.put(level, new DataEntry(command));
    return this;
  }

  Thresholds list(int level, String... commands) {
    DataList.Mut list = new DataList.Mut();
    for (String command : commands) {
      list.add(new DataEntry(command));
    }
    levels.put(level, new DataEntry(list));
    return this;
  }

  public Map<Integer, List<String>> commands() {
    return read(new ConfigSection(levels), UnaryOperator.identity());
  }

  public static Map<Integer, List<String>> read(ConfigSection source, UnaryOperator<String> resolve) {
    Map<Integer, List<String>> result = new LinkedHashMap<>();
    for (String key : source.keys()) {
      List<String> commands = new ArrayList<>();
      if (source.isList(key)) {
        commands.addAll(source.getStringList(key));
      } else {
        commands.add(source.getString(key));
      }
      commands.replaceAll(resolve);
      result.put(Integer.parseInt(key), Collections.unmodifiableList(commands));
    }
    return Collections.unmodifiableMap(result);
  }
}
