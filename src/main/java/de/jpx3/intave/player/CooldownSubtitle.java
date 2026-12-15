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

package de.jpx3.intave.player;

import com.viaversion.nbt.tag.StringTag;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.wire.chat.TitleWirePacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.user.User;

/** Per-player state, updated on the connection's client tick boundaries. */
public final class CooldownSubtitle {
  private static final int RECENT_TICKS = 20;
  private static final int TITLE_REFRESH_TICKS = 2 * RECENT_TICKS;
  private static final ChatComponent EMPTY_TEXT = ChatComponent.legacy("");

  private String previousRange;
  private Packet subtitle;
  private int recentTicksLeft;
  private int ticksUntilTitleRefresh;

  public CooldownSubtitle(String initialRange) {
    previousRange = initialRange;
  }

  public void tick(User user, String range) {
    boolean sendsTickEnd = user.meta().protocol().sendsClientTickEnd();
    int protocol = user.protocolVersion();
    if (protocol < 47) return;
    boolean changed = !range.equals(previousRange);
    if (changed) {
      if (subtitle == null) {
        int stay = sendsTickEnd ? TITLE_REFRESH_TICKS + 2 : RECENT_TICKS;
        PacketSender.sendSilently(user, TitleWirePacket.animation(protocol, 0, stay, 0));
      }
      previousRange = range;
      subtitle = TitleWirePacket.subtitle(protocol, ChatComponent.nbt(new StringTag(range)));
      recentTicksLeft = RECENT_TICKS;
    }
    if (recentTicksLeft == 0) {
      hide(user);
      return;
    }
    recentTicksLeft--;
    // Older clients can omit idle movement. Let their HUD expire the subtitle between changes.
    if (!sendsTickEnd && !changed) return;
    // Setting a subtitle does not start or extend the client's title timer.
    if (ticksUntilTitleRefresh == 0 || !sendsTickEnd) {
      PacketSender.sendSilently(user, TitleWirePacket.title(protocol, EMPTY_TEXT));
      ticksUntilTitleRefresh = TITLE_REFRESH_TICKS;
    }
    PacketSender.sendSilently(user, subtitle);
    ticksUntilTitleRefresh--;
  }

  public void hide(User user) {
    if (subtitle == null) return;
    PacketSender.sendSilently(user, TitleWirePacket.clear(user.protocolVersion(), true));
    subtitle = null;
    ticksUntilTitleRefresh = 0;
    recentTicksLeft = 0;
  }
}
