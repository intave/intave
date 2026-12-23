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

package de.jpx3.intave.check.network;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckConfiguration.CheckSettings;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.network.timer.MicroBlink;
import de.jpx3.intave.check.network.timer.PlayerTime;
import de.jpx3.intave.check.network.timer.VelocityDelay;
import de.jpx3.intave.check.network.timer.VelocityJump;
import de.jpx3.intave.user.User;

public final class Timer extends Check {
  private final CheckViolationLevelDecrementer decrementer;

  private final boolean highToleranceMode;
  private final boolean reverseBlink;
  private final boolean reverseLag;
  private final boolean lowTolerance;
  private int blinkLimit;
  private final int timerTolerance;
  private final boolean detectPulseBlink;
  private final PlayerTime playerTime;
  private final MicroBlink microBlink;

  public Timer() {
    super("Timer", "timer");
    this.decrementer = new CheckViolationLevelDecrementer(this, 0.2);
    CheckSettings settings = configuration().settings();

    reverseBlink = settings.boolBy("reverse-blink", true);

    // deprecated
    highToleranceMode = settings.boolBy("high-tolerance", false);
    lowTolerance = settings.boolBy("low-tolerance", false);
    // reverse lag just sucks
    reverseLag = settings.boolBy("reverse-lag", false);

    blinkLimit = settings.intBy("blink-limit", (lowTolerance ? 100 : -1));
    if (blinkLimit < 60 && blinkLimit >= 0) {
      blinkLimit = 60;
    }
    timerTolerance = settings.intBy("tolerance", 1);
    detectPulseBlink = settings.boolBy("block-pulse-blink", lowTolerance);

    this.playerTime = new PlayerTime(this);
    appendCheckPart(playerTime);

    this.microBlink = new MicroBlink(this);
    appendCheckPart(microBlink);

    appendPlayerCheckPart(VelocityDelay.class);
    appendPlayerCheckPart(VelocityJump.class);
  }

  public void receiveMovement(User user) {
    playerTime.receiveMovement(user);
    microBlink.receiveMovement(user);
  }

  public void receiveRiderLook(User user) {
    // On older clients a rider look can be the only movement each tick. Refresh the heartbeat limit.
    if (!user.meta().protocol().sendsClientTickEnd()) {
      playerTime.receiveMovement(user);
    }
  }

  @Override
  public boolean enabled() {
    return true;
  }

  @Override
  public boolean performLinkage() {
    return true;
  }

  public boolean highToleranceMode() {
    return highToleranceMode;
  }

  public boolean lowToleranceMode() {
    return lowTolerance;
  }

  public boolean reverseBlink() {
    return reverseBlink;
  }

  public boolean reverseLag() {
    return reverseLag;
  }

  public int blinkLimit() {
    return blinkLimit;
  }

  public int timerTolerance() {
    return timerTolerance;
  }

  public boolean detectPulseBlink() {
    return detectPulseBlink;
  }

  public CheckViolationLevelDecrementer decrementer() {
    return decrementer;
  }
}
