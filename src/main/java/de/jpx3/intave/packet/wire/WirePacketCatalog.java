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

package de.jpx3.intave.packet.wire;

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.wire.ability.AbilityInWirePacket;
import de.jpx3.intave.packet.wire.ability.AbilityOutWirePacket;
import de.jpx3.intave.packet.wire.block.*;
import de.jpx3.intave.packet.wire.chat.*;
import de.jpx3.intave.packet.wire.chunk.*;
import de.jpx3.intave.packet.wire.client.ClientCommandWirePacket;
import de.jpx3.intave.packet.wire.client.ClientSettingsWirePacket;
import de.jpx3.intave.packet.wire.client.ClientTickEndWirePacket;
import de.jpx3.intave.packet.wire.connection.*;
import de.jpx3.intave.packet.wire.cookie.CookieRequestWirePacket;
import de.jpx3.intave.packet.wire.cookie.CookieResponseWirePacket;
import de.jpx3.intave.packet.wire.cookie.StoreCookieWirePacket;
import de.jpx3.intave.packet.wire.entity.*;
import de.jpx3.intave.packet.wire.item.*;
import de.jpx3.intave.packet.wire.payload.*;
import de.jpx3.intave.packet.wire.player.*;
import de.jpx3.intave.packet.wire.recipe.PlaceRecipeWirePacket;
import de.jpx3.intave.packet.wire.scoreboard.*;
import de.jpx3.intave.packet.wire.tabcomplete.CommandsWirePacket;
import de.jpx3.intave.packet.wire.tabcomplete.TabCompleteRequestWirePacket;
import de.jpx3.intave.packet.wire.tabcomplete.TabCompleteResponseWirePacket;
import de.jpx3.intave.packet.wire.vehicle.ClientboundVehicleMoveWirePacket;
import de.jpx3.intave.packet.wire.vehicle.VehicleMoveWirePacket;
import de.jpx3.intave.packet.wire.window.*;
import de.jpx3.intave.packet.wire.world.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

final class WirePacketCatalog {
	private WirePacketCatalog() {
	}

	static List<Class<? extends Packet>> packetClasses() {
		List<Class<?>> packets = new ArrayList<>(Arrays.<Class<?>>asList(
			AddEntityMotionWirePacket.class,
			BundleDelimiterWirePacket.class,
			ClientTickEndWirePacket.class,
			ClientboundVehicleMoveWirePacket.class,
			PlayerLoadedWirePacket.class,
			TickingStateWirePacket.class,
			TickingStepWirePacket.class,
			ConfigurationAckWirePacket.class,
			AbilityOutWirePacket.class,
			BlockChangedAckWirePacket.class,
			BlockBreakAckWirePacket.class,
			ViewCenterWirePacket.class,
			ViewDistanceWirePacket.class,
			ChunkBatchStartWirePacket.class,
			ChunkBatchFinishedWirePacket.class,
			ChunkBatchReceivedWirePacket.class,
			ContainerSlotStateWirePacket.class,
			SetBeaconWirePacket.class,
			HandshakeWirePacket.class,
			LoginDisconnectWirePacket.class,
			PingWirePacket.class,
			PongWirePacket.class,
			CookieRequestWirePacket.class,
			CookieResponseWirePacket.class,
			StoreCookieWirePacket.class,
			CameraWirePacket.class,
			AttackEntityWirePacket.class,
			HurtAnimationWirePacket.class,
			SwingAnimationWirePacket.class,
			SpectateWirePacket.class,
			SpectateEntityWirePacket.class,
			SpectatorActionWirePacket.class,
			MountEntityWirePacket.class,
			EntityStatusWirePacket.class,
			InteractEntityWirePacket.class,
			HeldItemSlotWirePacket.class,
			PickItemWirePacket.class,
			PickItemFromBlockWirePacket.class,
			PickItemFromEntityWirePacket.class,
			SpawnEntityExperienceOrbWirePacket.class,
			SpawnEntityPaintingWirePacket.class,
			SpawnEntityWeatherWirePacket.class,
			EntityHeadRotationWirePacket.class,
			EntitySoundWirePacket.class,
			WorldParticlesWirePacket.class,
			CustomSoundEffectWirePacket.class,
			NamedSoundEffectWirePacket.class,
			PlayerInfoRemoveWirePacket.class,
			TitleAnimationWirePacket.class,
			ClearTitlesWirePacket.class,
			TransactionWirePacket.class,
			TransactionAckWirePacket.class,
			WorldBorderWirePacket.class,
			WorldBorderInitializeWirePacket.class,
			WorldBorderSetCenterWirePacket.class,
			WorldBorderSetSizeWirePacket.class,
			WorldBorderLerpSizeWirePacket.class,
			WorldBorderWarningDelayWirePacket.class,
			WorldBorderWarningDistanceWirePacket.class,
			GameStateChangeWirePacket.class
		));
		packets.addAll(AbilityInWirePacket.registeredClasses());
		packets.addAll(MapChunkBulkWirePacket.registeredClasses());
		packets.addAll(PayloadOutWirePacket.registeredClasses());
		packets.addAll(PayloadInWirePacket.registeredClasses());
		packets.addAll(BedUseWirePacket.registeredClasses());
		packets.addAll(ExperienceWirePacket.registeredClasses());
		packets.addAll(UpdateHealthWirePacket.registeredClasses());
		packets.addAll(ArmAnimationWirePacket.registeredClasses());
		packets.addAll(AttachEntityWirePacket.registeredClasses());
		packets.addAll(EntityAttributesWirePacket.registeredClasses());
		packets.addAll(BlockBreakAnimationWirePacket.registeredClasses());
		packets.addAll(BlockDigWirePacket.registeredClasses());
		packets.addAll(BlockInteractionWirePacket.registeredClasses());
		packets.addAll(CarriedItemSlotWirePacket.registeredClasses());
		packets.addAll(ChatInWirePacket.registeredClasses());
		packets.addAll(ChatOutWirePacket.registeredClasses());
		packets.addAll(SetActionBarTextWirePacket.registeredClasses());
		packets.addAll(LegacyTitleWirePacket.registeredClasses());
		packets.addAll(TitleWirePacket.registeredClasses());
		packets.addAll(SubtitleWirePacket.registeredClasses());
		packets.addAll(SystemChatWirePacket.registeredClasses());
		packets.addAll(ChatCommandWirePacket.registeredClasses());
		packets.addAll(SignedChatCommandWirePacket.registeredClasses());
		packets.addAll(PlayerInfoWirePacket.registeredClasses());
		packets.addAll(ChunksBiomesWirePacket.registeredClasses());
		packets.addAll(ClientCommandWirePacket.registeredClasses());
		packets.addAll(ClientSettingsWirePacket.registeredClasses());
		packets.addAll(DisconnectWirePacket.registeredClasses());
		packets.addAll(EntityAnimationWirePacket.registeredClasses());
		packets.addAll(EntityDestroyWirePacket.registeredClasses());
		packets.addAll(EntitySpawnWirePacket.registeredClasses());
		packets.addAll(LivingEntitySpawnWirePacket.registeredClasses());
		packets.addAll(NamedEntitySpawnWirePacket.registeredClasses());
		packets.addAll(EntityEquipmentWirePacket.registeredClasses());
		packets.addAll(EntityEffectWirePacket.registeredClasses());
		packets.addAll(EntityLookWirePacket.registeredClasses());
		packets.addAll(EntityMetadataWirePacket.registeredClasses());
		packets.addAll(EntityPositionSyncWirePacket.registeredClasses());
		packets.addAll(EntityPositionWirePacket.registeredClasses());
		packets.addAll(EntityRelativeMoveLookWirePacket.registeredClasses());
		packets.addAll(EntityRelativeMoveWirePacket.registeredClasses());
		packets.addAll(EntityUseWirePacket.registeredClasses());
		packets.addAll(EntityVelocityWirePacket.registeredClasses());
		packets.addAll(ExplosionWirePacket.registeredClasses());
		packets.addAll(HorseWindowOpenWirePacket.registeredClasses());
		packets.addAll(ItemCooldownWirePacket.registeredClasses());
		packets.addAll(JoinGameWirePacket.registeredClasses());
		packets.addAll(KeepAliveWirePacket.registeredClasses());
		packets.addAll(KeepAliveResponseWirePacket.registeredClasses());
		packets.addAll(ResourcePackPushWirePacket.registeredClasses());
		packets.addAll(ResourcePackStatusWirePacket.registeredClasses());
		packets.addAll(LegacyWindowClickWirePacket.registeredClasses());
		packets.addAll(LightUpdateWirePacket.registeredClasses());
		packets.addAll(MapChunkWirePacket.registeredClasses());
		packets.addAll(MenuButtonWirePacket.registeredClasses());
		packets.addAll(MultiBlockChangeWirePacket.registeredClasses());
		packets.addAll(OpenScreenWirePacket.registeredClasses());
		packets.addAll(OpenSignEditorWirePacket.registeredClasses());
		packets.addAll(PlaceRecipeWirePacket.registeredClasses());
		packets.addAll(PlayerActionWirePacket.registeredClasses());
		packets.addAll(PlayerGroundWirePacket.registeredClasses());
		packets.addAll(PlayerInputWirePacket.registeredClasses());
		packets.addAll(PlayerPositionRotationWirePacket.registeredClasses());
		packets.addAll(PlayerPositionWirePacket.registeredClasses());
		packets.addAll(PlayerRotationWirePacket.registeredClasses());
		packets.addAll(ClientboundPlayerRotationWirePacket.registeredClasses());
		packets.addAll(PlayerTeleportWirePacket.registeredClasses());
		packets.addAll(RespawnWirePacket.registeredClasses());
		packets.addAll(RemoveEntityEffectWirePacket.registeredClasses());
		packets.addAll(ScoreboardDisplayWirePacket.registeredClasses());
		packets.addAll(ScoreboardObjectiveWirePacket.registeredClasses());
		packets.add(ResetScoreWirePacket.class);
		packets.addAll(ScoreboardScoreWirePacket.registeredClasses());
		packets.addAll(ScoreboardTeamWirePacket.registeredClasses());
		packets.addAll(BlockActionWirePacket.registeredClasses());
		packets.addAll(SingleBlockChangeWirePacket.registeredClasses());
		packets.addAll(SignUpdateWirePacket.registeredClasses());
		packets.addAll(CommandsWirePacket.registeredClasses());
		packets.addAll(TabCompleteRequestWirePacket.registeredClasses());
		packets.addAll(TabCompleteResponseWirePacket.registeredClasses());
		packets.addAll(TeleportAcceptWirePacket.registeredClasses());
		packets.addAll(TimeUpdateWirePacket.registeredClasses());
		packets.addAll(UnloadChunkWirePacket.registeredClasses());
		packets.addAll(UseItemWirePacket.registeredClasses());
		packets.addAll(VehicleMoveWirePacket.registeredClasses());
		packets.addAll(WindowClickWirePacket.registeredClasses());
		packets.addAll(WindowCloseWirePacket.registeredClasses());
		packets.addAll(ClientboundWindowCloseWirePacket.registeredClasses());
		packets.addAll(WindowItemsWirePacket.registeredClasses());
		packets.addAll(WindowSetSlotWirePacket.registeredClasses());
		packets.addAll(CreativeSlotWirePacket.registeredClasses());
		packets.addAll(SetCursorItemWirePacket.registeredClasses());
		packets.addAll(SetPlayerInventoryWirePacket.registeredClasses());
//		IntaveLogger logger = IntaveLogger.logger();
//		if (logger != null) {
//			logger.info(packets.size() + " wire packet classes registered");
//		}
		return packets.stream()
			.<Class<? extends Packet>>map(type -> type.asSubclass(Packet.class))
			.collect(Collectors.toList());
	}
}
