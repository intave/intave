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

package de.jpx3.intave.packet.contract.immutable;

import com.viaversion.nbt.tag.CompoundTag;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.share.MinecraftKey;

import java.util.List;

public interface JoinGamePacket extends Packet, DimensionChange {
	int entityId();

	boolean hardcore();

	int maxPlayers();

	boolean areWorldKeysAvailable();

	List<MinecraftKey> worldKeys();

	boolean isRegistryDataAvailable();

	/** Returns a detached copy of the registries sent during login. */
	CompoundTag registryData();

	boolean isViewDistanceAvailable();

	int viewDistance();

	boolean isSimulationDistanceAvailable();

	int simulationDistance();

	boolean isReducedDebugInfoAvailable();

	boolean reducedDebugInfo();

	boolean isDeathScreenAvailable();

	boolean showDeathScreen();

	boolean isLimitedCraftingAvailable();

	boolean limitedCrafting();

	boolean isOnlineModeAvailable();

	boolean onlineMode();

	boolean isSecureChatEnforcementAvailable();

	boolean enforcesSecureChat();

	@Override
	default PacketType type() {
		return PacketType.Server.LOGIN;
	}
}
