/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.check.combat.autoclicker;

import de.jpx3.intave.check.Blueprint;
import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.immutable.ItemUseRequest;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.item.EquipmentSlot.MAIN_HAND;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.packet.contract.PacketType.Client.USE_ENTITY;
import static de.jpx3.intave.share.PlayerDigAction.DROP_ITEM;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_3;

public abstract class TickAlignedHistoryBlueprint<E extends TickAlignedMeta> extends Blueprint<Autoclicker, TickAlignedMeta, E> {
  private static final MinecraftKey EXPERIENCE_BOTTLE = MinecraftKey.withDefaultNamespace("experience_bottle");
  private int historyLength = 80;

  public TickAlignedHistoryBlueprint(Autoclicker parentCheck, Class<? extends E> metaClass) {
    super(parentCheck, metaClass);
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public final void clientAttackUpdate(User user, EntityInteraction packet, PacketReceiveEvent event) {
    if (event.packetId() == USE_ENTITY && packet.action() == EntityUseAction.ATTACK) {
      metaOf(user).attacks++;
      return;
    }
    if (user.protocolVersion() < VER_26_3
      && (packet.action() == EntityUseAction.INTERACT || packet.action() == EntityUseAction.INTERACT_AT)) {
      recordItemUseSwing(user, packet.hand(), event.incomingPacketNumber());
    }
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public final void clientUseItem(User user, ItemUseRequest packet, PacketReceiveEvent event) {
    // From 26.3 ArmSwing represents a punch, even immediately after item use.
    if (user.protocolVersion() >= VER_26_3) {
      return;
    }
    PlayerHand hand = normalizedHand(packet.hand());
    if (packet.isDirectItemUseRequest() && !user.meta().inventory().hasEquipped(hand.equipmentSlot(), EXPERIENCE_BOTTLE)) {
      return;
    }
    recordItemUseSwing(user, hand, event.incomingPacketNumber());
  }

  private void recordItemUseSwing(User user, PlayerHand hand, long packetNumber) {
    TickAlignedMeta meta = metaOf(user);
    meta.itemUsePacketNumber = packetNumber;
    meta.itemUseHand = normalizedHand(hand);
  }

  private static PlayerHand normalizedHand(PlayerHand hand) {
    return hand == null ? PlayerHand.MAIN_HAND : hand;
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public final void clientSwingUpdate(User user, ArmSwing packet, PacketReceiveEvent event) {
    TickAlignedMeta meta = metaOf(user);
    boolean itemUseSwing = meta.itemUsePacketNumber != 0 && event.incomingPacketNumber() == meta.itemUsePacketNumber + 1
      && normalizedHand(packet.hand()) == meta.itemUseHand;
    meta.itemUsePacketNumber = 0;
    if (!itemUseSwing) {
      meta.clicks++;
    }
  }

  @OnReceive(priority = LATER, stage = BEFORE)
  public final void clientDigUpdate(User user, BlockDigPacket packet) {
    TickAlignedMeta meta = metaOf(user);
    capturePendingBreakState(user, meta);
    PlayerDigAction digType = packet.action();
    if (digType == null || (digType == DROP_ITEM && user.meta().inventory().isKnownEmpty(MAIN_HAND))) {
      return;
    }
    meta.places++;
    meta.pendingBreakState = true;
  }

  private void capturePendingBreakState(User user, TickAlignedMeta meta) {
    // Interaction processes the dig downstream. Sample its result on the next dig or client tick.
    if (meta.pendingBreakState) {
      meta.breakingBlock = user.meta().attack().inBreakProcess;
      meta.pendingBreakState = false;
    }
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public final void clientTickUpdate(User user, OncePerTick packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) {
      return;
    }
    TickAlignedMeta meta = metaOf(user);
    capturePendingBreakState(user, meta);
    TickAction action = TickAction.NOTHING;
    int intensity = 0;

    if (meta.clicks > 0) {
      action = TickAction.CLICK;
      intensity = meta.clicks;
    }
    if (meta.attacks > 0) {
      action = TickAction.ATTACK;
      intensity = meta.attacks;
    } else if (meta.places > 0) {
      action = TickAction.PLACE;
      intensity = meta.places;
    }
    append(user, action, intensity);
    meta.attacks = 0;
    meta.clicks = 0;
    meta.places = 0;
    meta.tickCount++;

    if (meta.tickCount % meta.historyLength == 0) {
      analyzeClicks(user, metaOf(user));
    }
  }

  public abstract void analyzeClicks(User user, E meta);

  public final void flag(User user, String messageKey, int vl) {
    String details = "pattern: " + buildHistoryString(user);
    Violation violation = Violation.builderFor(Autoclicker.class)
      .forUser(user).withDefaultThreshold()
      .withTranslatedMessage(messageKey).withDetails(details)
      .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES).withVL(vl).build();
    Modules.violationProcessor().processViolation(violation);
  }

  private String buildHistoryString(User user) {
    TickAlignedMeta meta = metaOf(user);
    StringBuilder builder = new StringBuilder();
    for (int i = 0; i < meta.historyLength; i++) {
      TickAction action = meta.tickActions.get(i);
      int intensity = meta.tickIntensity.get(i);
      builder.append(action.repChar());//.append(intensity);
      if (intensity > 1) {
        builder.append("!").append(intensity);
      }
    }

    int maxCps = 0;
    for (int i = 0; i < meta.historyLength - 20; i++) {
      // accumulate
      int cps = 0;
      for (int j = i; j < i + 20; j++) {
        TickAction action = meta.tickActions.get(j);
        int intensity = meta.tickIntensity.get(j);
        if (action == TickAction.CLICK || action == TickAction.ATTACK) {
          cps += intensity;
        }
      }
      maxCps = Math.max(maxCps, cps);
    }

//    if (IntaveControl.GOMME_MODE) {
//      String cpsFormatted = MathHelper.formatDouble(clicks, 2);
      builder.append(" up to ").append(maxCps).append("cps");
//    }
    return builder.toString();
  }

  protected boolean inBlockBreak(User user, E meta, TickAction action, int intensity) {
    return meta.breakingBlock;
  }

  public final void append(User user, TickAction action, int intensity) {
    E baseMeta = metaOf(user);

    if (action == TickAction.NOTHING) {
      baseMeta.breakingBlock = false;
    }
    baseMeta.inBlockBreak.remove(0);
    baseMeta.inBlockBreak.add(inBlockBreak(user, baseMeta, action, intensity));
    baseMeta.tickActions.remove(0);

//    if (removed == TickAction.NOTHING || inBlockBreak) {
//    } else {
//    }
//    baseMeta.streakLength.remove(0);
//    if (action == TickAction.NOTHING) {
//      baseMeta.streakLength.add(currentClickStreak > 4 ? currentClickStreak : 0);
//      currentClickStreak = 0;
//    } else {
//      baseMeta.streakLength.add(0);
//      currentClickStreak++;
//    }
    baseMeta.tickActions.add(action);
    baseMeta.tickIntensity.remove(0);
    baseMeta.tickIntensity.add(intensity);
  }

  public enum TickAction {
    NOTHING('_'),
    CLICK('C'),
    ATTACK('A'),
    PLACE('P'),
    ;
    private final char representation;

    TickAction(char representation) {
      this.representation = representation;
    }

    public char repChar() {
      return representation;
    }
  }
}

