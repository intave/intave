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

package de.jpx3.intave.packet.injection;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.Tag;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.world.DimensionTypes;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;

/** Registries synchronized with a single client during configuration. */
public final class Registries {
	private static final MinecraftKey WORLD_CLOCK = MinecraftKey.withDefaultNamespace("world_clock");
	private final Binding binding;
	private List<String> worldClocks = Collections.emptyList();
	private List<String> pendingWorldClocks;
	private DimensionTypes dimensions = new DimensionTypes();
	private DimensionTypes pendingDimensions;

	Registries(Binding binding) {
		this.binding = binding;
	}

	void onPacketSend(List<ByteBuf> outgoing) {
		if (binding.connectionState() != CONFIGURATION) {
			return;
		}
		int registryDataId = PacketTypeRegistries.clientbound().idOf(CONFIGURATION, PacketType.Server.REGISTRY_DATA, binding.protocolVersion());
		for (ByteBuf frame : outgoing) {
			ByteBuf payload = frame.duplicate();
			if (ByteBufStreamCodecs.VARINT.decode(payload) != registryDataId) {
				continue;
			}
			readRegistryData(payload);
		}
	}

	private void readRegistryData(ByteBuf input) {
		if (pendingDimensions == null) {
			pendingDimensions = new DimensionTypes();
			pendingWorldClocks = new ArrayList<>();
		}
		if (binding.protocolVersion() < 766) {
			pendingDimensions.readRegistry((CompoundTag) ByteBufStreamCodecs.TRUSTED_TAG.decode(input));
			return;
		}
		MinecraftKey registry = MinecraftKey.STREAM_CODEC.decode(input);
		boolean dimensionTypes = DimensionTypes.REGISTRY_KEY.equals(registry);
		if (!dimensionTypes && !WORLD_CLOCK.equals(registry)) {
			return;
		}
		int count = ByteBufStreamCodecs.count(input, input.readableBytes() / 2);
		for (int i = 0; i < count; i++) {
			MinecraftKey name = MinecraftKey.STREAM_CODEC.decode(input);
			Tag data = input.readBoolean() ? ByteBufStreamCodecs.TAG.decode(input) : null;
			if (dimensionTypes) {
				pendingDimensions.add(name, (CompoundTag) data);
			} else {
				pendingWorldClocks.add(name.fullKey());
			}
		}
	}

	void onStateChange(ConnectionState previous, ConnectionState next) {
		if (previous != CONFIGURATION || next != PLAY) {
			return;
		}
		// A tag-only reconfiguration retains the client's existing registries.
		if (pendingDimensions != null) {
			dimensions = pendingDimensions;
			pendingDimensions = null;
			worldClocks = pendingWorldClocks;
			pendingWorldClocks = null;
		}
	}

	public DimensionTypes dimensionTypes() {
		return dimensions;
	}

	public @Nullable String worldClockName(int id) {
		return id >= 0 && id < worldClocks.size() ? worldClocks.get(id) : null;
	}
}
