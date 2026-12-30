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

package de.jpx3.intave.check.network.protocol.constraints;

import de.jpx3.intave.packet.contract.immutable.OpenSignEditorPacket;
import de.jpx3.intave.packet.contract.immutable.OpenScreenPacket;
import de.jpx3.intave.packet.contract.immutable.SignUpdatePacket;
import de.jpx3.intave.packet.contract.immutable.WindowOpen;
import de.jpx3.intave.share.BlockPosition;

import java.util.ArrayList;
import java.util.List;

/** Possible client screens between server writes and the next matched feedback. */
public final class ScreenHistory {
  private static final int MAX_TRACKED_SCREENS = 64;

  private final List<Window> windows = new ArrayList<>();
  private final List<Editor> editors = new ArrayList<>();
  private int confirmedEditors;
  private boolean pendingMenu;
  private boolean unknownMenu;
  private int unknownEditors;
  private long lastUnknownEditor;
  private long lastRespawn;

  public void reset(boolean joined) {
    windows.clear();
    editors.clear();
    confirmedEditors = 0;
    pendingMenu = false;
    unknownMenu = !joined;
    unknownEditors = joined ? 0 : 1;
    lastUnknownEditor = 0;
    lastRespawn = 0;
  }

  public void sentRespawn() {
    // Replacing a screen can itself send the old editor's update. Earlier clicks
    // and closes may also still be in flight until the respawn is processed.
    sentClose();
    lastRespawn = System.nanoTime();
  }

  public void sentMenu(WindowOpen packet) {
    ScreenMenu menu = ScreenMenu.OTHER;
    if (packet instanceof OpenScreenPacket && ((OpenScreenPacket) packet).isBeaconMenu()) {
      menu = ScreenMenu.BEACON;
    } else if ("minecraft:crafter_3x3".equals(packet.menuType())) {
      menu = ScreenMenu.CRAFTER;
    }
    recordWindow(packet.containerId(), menu);
  }

  public void sentClose() {
    recordWindow(0, ScreenMenu.OTHER);
  }

  private void recordWindow(int id, ScreenMenu menu) {
    if (windows.size() == MAX_TRACKED_SCREENS) {
      windows.clear();
      unknownMenu = true;
    }
    windows.add(new Window(id, menu));
    pendingMenu = true;
  }

  public void sentEditor(OpenSignEditorPacket packet) {
    BlockPosition position = packet.blockPosition();
    if (position != null) {
      // Repeated opens without a block entity can go unanswered forever.
      if (editors.size() == MAX_TRACKED_SCREENS) {
        unknownEditors += editors.size();
        lastUnknownEditor = editors.get(editors.size() - 1).sentAt;
        editors.clear();
        confirmedEditors = 0;
      }
      editors.add(new Editor(position, packet.frontText()));
    }
  }

  public boolean awaitingFeedback() {
    return pendingMenu || confirmedEditors < editors.size() || unknownEditors > 1 || lastRespawn != 0;
  }

  public void confirmedThrough(long sentAt) {
    for (int i = windows.size() - 1; pendingMenu && i >= 0; i--) {
      if (sentAt - windows.get(i).sentAt > 0) {
        if (i > 0) {
          windows.subList(0, i).clear();
        }
        pendingMenu = windows.size() > 1;
        unknownMenu = false;
        break;
      }
    }
    // An open for a missing block entity is ignored. Feedback only proves
    // that at most one of the processed editors can still send an update.
    if (lastRespawn != 0 && sentAt - lastRespawn > 0) {
      editors.removeIf(editor -> lastRespawn - editor.sentAt > 0);
      confirmedEditors = 0;
      if (lastUnknownEditor == 0 || lastRespawn - lastUnknownEditor > 0) {
        unknownEditors = 0;
      }
      lastRespawn = 0;
    }
    if (unknownEditors > 1 && sentAt - lastUnknownEditor > 0) {
      unknownEditors = 1;
    }
    while (confirmedEditors < editors.size() && sentAt - editors.get(confirmedEditors).sentAt > 0) {
      confirmedEditors++;
    }
  }

  public boolean updateSign(SignUpdatePacket packet) {
    // An evicted editor may share the same position as a newer, pending open.
    // Consume the oldest possibility first so the newer one remains available.
    if (unknownEditors > 0) {
      unknownEditors--;
      editors.subList(0, confirmedEditors).clear();
      confirmedEditors = 0;
      return true;
    }
    BlockPosition position = packet.blockPosition();
    for (int i = 0; i < editors.size(); i++) {
      Editor editor = editors.get(i);
      if (editor.front == packet.frontText() && editor.position.equals(position)) {
        editors.subList(0, Math.max(i + 1, confirmedEditors)).clear();
        confirmedEditors = 0;
        return true;
      }
    }
    return false;
  }

  public boolean possible(ScreenMenu menu, Integer id) {
    if (unknownMenu) {
      return true;
    }
    for (Window window : windows) {
      if (window.matches(menu, id)) {
        return true;
      }
    }
    return false;
  }

  public void closed(int id, boolean beacon) {
    if (unknownMenu) {
      // The close can refer to an evicted window with a reused ID.
      return;
    }
    // Later opens, even with a reused ID, can still be in flight.
    for (int i = 0; i < windows.size(); i++) {
      Window window = windows.get(i);
      if (window.id == id && (!beacon || window.menu == ScreenMenu.BEACON)) {
        windows.subList(0, i + 1).clear();
        pendingMenu = !windows.isEmpty();
        break;
      }
    }
  }

  private static final class Window {
    private final long sentAt = System.nanoTime();
    private final int id;
    private final ScreenMenu menu;

    private Window(int id, ScreenMenu menu) {
      this.id = id;
      this.menu = menu;
    }

    private boolean matches(ScreenMenu menu, Integer id) {
      return this.menu == menu && (id == null || this.id == id);
    }
  }

  private static final class Editor {
    private final long sentAt = System.nanoTime();
    private final BlockPosition position;
    private final boolean front;

    private Editor(BlockPosition position, boolean front) {
      this.position = position;
      this.front = front;
    }
  }
}
