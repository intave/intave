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

  public enum Menu {
    BEACON, CRAFTER, OTHER
  }

  private final List<Window> windows = new ArrayList<>();
  private final List<Editor> editors = new ArrayList<>();
  private int confirmedEditors;
  private boolean pendingMenu;
  private boolean unknownMenu;
  private boolean unknownEditor;

  public void reset(boolean joined) {
    windows.clear();
    editors.clear();
    confirmedEditors = 0;
    pendingMenu = false;
    unknownMenu = unknownEditor = !joined;
  }

  public void sentMenu(WindowOpen packet) {
    Menu menu = Menu.OTHER;
    if (packet instanceof OpenScreenPacket && ((OpenScreenPacket) packet).isBeaconMenu()) {
      menu = Menu.BEACON;
    } else if ("minecraft:crafter_3x3".equals(packet.menuType())) {
      menu = Menu.CRAFTER;
    }
    recordWindow(packet.containerId(), menu);
  }

  public void sentClose() {
    recordWindow(0, Menu.OTHER);
  }

  private void recordWindow(int id, Menu menu) {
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
        editors.clear();
        confirmedEditors = 0;
        unknownEditor = true;
      }
      editors.add(new Editor(position, packet.frontText()));
    }
  }

  public boolean awaitingFeedback() {
    return pendingMenu || confirmedEditors < editors.size();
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
    while (confirmedEditors < editors.size() && sentAt - editors.get(confirmedEditors).sentAt > 0) {
      confirmedEditors++;
    }
  }

  public boolean updateSign(SignUpdatePacket packet) {
    BlockPosition position = packet.blockPosition();
    for (int i = 0; i < editors.size(); i++) {
      Editor editor = editors.get(i);
      if (editor.front == packet.frontText() && editor.position.equals(position)) {
        editors.subList(0, Math.max(i + 1, confirmedEditors)).clear();
        confirmedEditors = 0;
        unknownEditor = false;
        return true;
      }
    }
    boolean unobserved = unknownEditor;
    unknownEditor = false;
    return unobserved;
  }

  public boolean possible(Menu menu, Integer id) {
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
    // Later opens, even with a reused ID, can still be in flight.
    for (int i = 0; i < windows.size(); i++) {
      Window window = windows.get(i);
      if (window.id == id && (!beacon || window.menu == Menu.BEACON)) {
        windows.subList(0, i + 1).clear();
        pendingMenu = !windows.isEmpty();
        break;
      }
    }
    unknownMenu = false;
  }

  private static final class Window {
    private final long sentAt = System.nanoTime();
    private final int id;
    private final Menu menu;

    private Window(int id, Menu menu) {
      this.id = id;
      this.menu = menu;
    }

    private boolean matches(Menu menu, Integer id) {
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
