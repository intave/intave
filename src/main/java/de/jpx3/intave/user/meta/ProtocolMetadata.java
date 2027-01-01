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

package de.jpx3.intave.user.meta;

import de.jpx3.intave.adapter.ViaVersionAdapter;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.entity.position.RotationTarget;
import de.jpx3.intave.packet.contract.immutable.ClientSettingsPacket.MainHand;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.LanguagePreference;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersionConverter;
import org.bukkit.entity.Player;

import java.util.concurrent.atomic.AtomicReference;

import static de.jpx3.intave.entity.position.RotationTarget.*;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class ProtocolMetadata {
  public static int VERSION_DETAILS = 97; // secret integer for security - DO NOT MODIFY
  public static int MARKED_FOR_PLAYER_REPORT = 78; // secret integer for security - DO NOT MODIFY

  private MinecraftVersion minecraftVersion;
  private String versionString;
  private volatile String clientBrand = "Unknown";
  private volatile @Nullable String locale;
  public final AtomicReference<LanguagePreference> languagePreference = new AtomicReference<>(new LanguagePreference(null));
  private @Nullable MainHand mainHand;
  private int protocolVersion;
  private boolean inputPacketsAvailable = true;
  private final User user;
  private int refreshes;

  public ProtocolMetadata(Player player, User user) {
    this.user = user;
    this.refresh(player);
  }

  public ProtocolMetadata(User user, int protocolVersion) {
    this.user = user;
    this.setProtocolVersion(protocolVersion);
  }

  public void refresh(Player player) {
    setProtocolVersion(player == null ? -1 : ViaVersionAdapter.protocolVersionOf(player));
    this.refreshes++;
  }

  private String versionAsString(int protocolVersion) {
    return ProtocolVersionConverter.versionByProtocolVersion(protocolVersion);
  }

  @Deprecated
  public int protocolVersion() {
    return protocolVersion;
  }

  public void setProtocolVersion(int protocolVersion) {
    String versionString = versionAsString(protocolVersion);
    if (protocolVersion <= 0) {
      protocolVersion = VER_INVALID;
      minecraftVersion = MinecraftVersions.VER1_19_1;
    } else {
      minecraftVersion = new MinecraftVersion(versionString);
      MinecraftVersion server = MinecraftVersion.current();
      MinecraftVersion client = new MinecraftVersion(versionString);
      behind = !client.isAtLeast(server);
    }
    this.protocolVersion = protocolVersion;
    this.versionString = versionString;
  }

  public boolean legacyTeleportAccept() {
    return protocolVersion <= VER_1_8;
  }

  public float cameraSneakOffset() {
    boolean legacySneakHeight = user.customClientSupport().isLegacySneakHeight();
    if (protocolVersion >= VER_1_13_2 && !legacySneakHeight) {
      return 0.35f;
    } else {
      return 0.08f;
    }
  }

  @Deprecated
  public float hitBoxHeightWhenSneaking() {
    if (protocolVersion >= VER_1_13_2) {
      return 1.5F;
    } else if (protocolVersion >= VER_1_9) {
      return 1.65F;
    }
    return 1.8F;
  }

  public String clientBrand() {
    return clientBrand;
  }

  public void setClientBrand(String clientBrand) {
    this.clientBrand = clientBrand;
  }

  public boolean emptyFlyingPacketsAreExplicitlySent() {
    return protocolVersion <= VER_1_8;
  }

  public boolean supportsInventoryAchievementPacket() {
    return protocolVersion <= VER_1_11_1;
  }

  public boolean supportsVehicleMovePackets() {
    return protocolVersion >= VER_1_9;
  }

  public boolean supportsTeleportAccepts() {
    return protocolVersion >= VER_1_9;
  }

  public boolean teleportAcceptIncludesPositionAndRotation() {
    return protocolVersion >= VER_26_3;
  }

  public boolean legacyTeleportRelativeMotionBehavior() {
    // Before 1.21.2 each relative position axis also retains its velocity.
    return protocolVersion >= VER_1_8 && protocolVersion < VER_1_21_2;
  }

  public boolean applyModernCollider() {
    return protocolVersion >= VER_1_14;
  }

  public boolean swimmingMechanics() {
    return protocolVersion >= VER_1_13;
  }

  public double fluidOnEyesOffset() {
    return protocolVersion >= VER_1_21 ? 0.0D : (double) 0.11111111F;
  }

  public boolean fluidSurfaceIncludesEyes() {
    return protocolVersion >= VER_26_1_1;
  }

  public boolean fluidHeightBasedLavaMovement() {
    return protocolVersion >= VER_1_16;
  }

  public boolean stagesEyeFluidState() {
    return protocolVersion >= VER_1_16;
  }

  public boolean fluidHeightUsesDoublePrecision() {
    return protocolVersion >= VER_26_1_1;
  }

  public boolean refreshesFluidStateAfterMove() {
    return protocolVersion >= VER_26_1_1 && protocolVersion < VER_26_4;
  }

  public boolean usesCombinedFluidInteraction() {
    return protocolVersion >= VER_26_4;
  }

  public boolean canUseElytra() {
    return protocolVersion >= VER_1_9;
  }

  public boolean predictsFallFlyingStart() {
    return protocolVersion >= VER_1_15;
  }

  public boolean affectedByLevitation() {
    return protocolVersion >= VER_1_12;
  }

  public boolean roundEnvironmentNumbers() {
    return protocolVersion < VER_1_14;
  }

  public boolean canSprintWhileSneaking() {
    return protocolVersion >= VER_1_14;
  }

  public boolean sprintWhenHandActive() {
    return protocolVersion >= VER_1_14 && protocolVersion != VER_1_21_4;
  }

  public boolean sprintCompatibleWithHandActive(
    boolean alreadySprinting, boolean underwater, boolean itemAllowsSprinting
  ) {
    if (protocolVersion >= VER_1_21_11 && itemAllowsSprinting) {
      return true;
    }
    if (!alreadySprinting) {
      return false;
    }
    return sprintWhenHandActive()
      || protocolVersion == VER_1_21_4 && underwater;
  }

  public boolean isPreMinecraft8() {
    return protocolVersion < VER_1_8;
  }

  public boolean delayedSneak() {
    return protocolVersion >= VER_1_15;
  }

  public boolean alternativeSneak() {
    return protocolVersion < VER_1_15 && protocolVersion >= VER_1_14;
  }

  public boolean motionResetOnCollision() {
    return protocolVersion < VER_1_14;
  }

  public boolean cavesAndCliffsUpdate() {
    return protocolVersion >= VER_1_17;
  }

  public boolean fireworkBoostTicksAfterPlayer() {
    return protocolVersion >= VER_1_17;
  }

  public boolean useItemMovementPacket() {
    return protocolVersion >= VER_1_17 && protocolVersion < VER_1_21;
  }

  public boolean maskedMotionPossible() {
    return protocolVersion >= VER_1_14 && protocolVersion <= VER_1_17;
  }

  public boolean beeUpdate() {
    return protocolVersion >= VER_1_15;
  }

  public boolean sendsFacings() {
    return protocolVersion <= VER_1_11_1;
  }

  public boolean aquaticUpdate() {
    return protocolVersion >= VER_1_13;
  }

  public boolean combatUpdate() {
    return protocolVersion >= VER_1_9;
  }

  public boolean hasAttackCooldown() {
    return protocolVersion >= VER_1_9;
  }

  public boolean trailsAndTailsUpdate() {
    return protocolVersion >= VER_1_20_1;
  }

  public boolean supportsInteractionRangeAttributes() {
    return protocolVersion >= VER_1_20_5;
  }

  public boolean supportsGravityAttribute() {
    return protocolVersion >= VER_1_20_5;
  }

  public boolean supportsStepHeightAttribute() {
    return protocolVersion >= VER_1_20_5;
  }

  public boolean supportsScaleAttribute() {
    return protocolVersion >= VER_1_20_5;
  }

  public boolean supportsMovementEfficiencyAttribute() {
    return protocolVersion >= VER_1_21;
  }

  public boolean supportsWaterMovementEfficiencyAttribute() {
    return protocolVersion >= VER_1_21;
  }

  public boolean supportsMovementAttributes() {
    return protocolVersion >= VER_26_2;
  }

  public boolean supportsSulfurGeysers() {
    return protocolVersion >= VER_26_2;
  }

  public boolean clientSpeculativeBlocks() {
    return protocolVersion >= VER_1_19_2;
  }

  public boolean fluidFlowBlockingTag() {
    return protocolVersion >= VER_26_3;
  }

  public boolean supportsPacketBundles() {
    return protocolVersion >= VER_1_19_4;
  }

  public double flyingPacketUncertaintyRadius() {
    if (protocolVersion >= VER_1_18_2) {
      return 0.0002 * 0.0002;
    } else {
      return 0.03;
    }
  }

  public boolean flyingPacketsCausePositionUncertainty() {
    return protocolVersion < VER_1_18_2;
  }

	public boolean newMotionClampLogic() {
		return protocolVersion >= VER_1_21_5;
	}

	public boolean bubbleColumnSurfaceUsesCollisionAndFluid() {
		return protocolVersion >= VER_1_21_5;
	}

	public boolean powderSnowInsideShapeUsesCollisionContext() {
		return protocolVersion >= VER_1_21_5;
	}

  public boolean newBlockEntityIntersectionLogic() {
    return protocolVersion >= VER_1_21_2;
  }

  public boolean oppositeBlockVectorBehavior() {
    return protocolVersion >= VER_1_14;
  }

  public boolean sendsClientTickEnd() {
    return protocolVersion >= VER_1_21_2;
  }

  public boolean supportsMountValidation() {
    // Horse travel uses the previous tick's keys. Verify input order and saddle tracking before extending the range.
    return sendsInputs() && sendsClientTickEnd() && protocolVersion <= VER_26_4_1;
  }

  public boolean sendsMovementAfterBlockEntities() {
    return protocolVersion >= VER_26_3;
  }

  public RotationTarget entityRotationTarget() {
    if (protocolVersion <= VER_1_14_4) {
      return PACKET_BASE;
    } else if (protocolVersion <= VER_1_20_1) {
      return CURRENT_POSITION;
    } else {
      return INTERPOLATION_TARGET;
    }
  }

  public boolean compensateEntitySnapDisplacement() {
    return protocolVersion >= VER_1_21_5;
  }

  public boolean deduplicatesEntityTargets() {
    return protocolVersion >= VER_1_21_9;
  }

  public boolean roundEntityEncoding() {
    return protocolVersion >= VER_1_19_3;
  }

  public boolean multipliesEntityInterpolation() {
    return protocolVersion >= VER_1_20_2;
  }

  public boolean sendsInputs() {
    return protocolVersion >= VER_1_21_2 && inputPacketsAvailable;
  }

  /** Whether this input source supplies full key packets, including during recording playback. */
  public void setInputPacketsAvailable(boolean inputPacketsAvailable) {
    this.inputPacketsAvailable = inputPacketsAvailable;
  }

  public boolean sendsAttackSwingPackets() {
    // Every supported client sends a separate swing for a normal attack. From 26.3 it sends Punch.
    return protocolVersion == VER_1_7_10 || protocolVersion >= VER_1_8;
  }

  public boolean sendsPlacementSwingPackets() {
    // 26.3 predicts the placement animation locally, without ServerboundSwingPacket.
    return protocolVersion < VER_26_3;
  }

  public void setLocale(String locale) {
    this.locale = locale;
  }

  public String locale() {
    String reported = locale;
    return reported == null ? "en_US" : reported;
  }

  public @Nullable String reportedLocale() {
    return locale;
  }

  public @Nullable MainHand mainHand() {
    return mainHand;
  }

  public void setMainHand(@Nullable MainHand mainHand) {
    this.mainHand = mainHand;
  }

  private Boolean behind;

  public boolean outdatedClient() {
    if (behind == null || refreshes < 2) {
      MinecraftVersion server = MinecraftVersion.current();
      MinecraftVersion client;
      try {
        client = new MinecraftVersion(versionAsString(protocolVersion));
      } catch (Exception exception) {
        client = MinecraftVersions.VER1_19_4;
      }
      behind = !client.isAtLeast(server);
    }
    return behind;
  }

  public String versionString() {
    return versionString;
  }

  public MinecraftVersion minecraftVersion() {
    return minecraftVersion;
  }
}
