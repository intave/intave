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

package de.jpx3.intave.packet.wire.connection;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.ResourcePackPushPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.UUID;

public final class ResourcePackPushWirePacket extends AbstractMutable implements ResourcePackPushPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, ResourcePackPushWirePacket> STREAM_CODEC =
		StreamCodec.compound(
			ByteBufStreamCodecs.UUID, ResourcePackPushWirePacket::id,
			ByteBufStreamCodecs.VARINT_STRING, ResourcePackPushWirePacket::url,
			ByteBufStreamCodecs.stringCodec(40), ResourcePackPushWirePacket::hash,
			ByteBufStreamCodecs.BOOLEAN, ResourcePackPushWirePacket::required,
			ByteBufStreamCodecs.optionalCodecOf(ChatComponent.NBT_CODEC), ResourcePackPushWirePacket::prompt,
			ResourcePackPushWirePacket::new
		);

	private final UUID id;
	private final String url;
	private final String hash;
	private final boolean required;
	private final @Nullable ChatComponent prompt;

	public ResourcePackPushWirePacket() {
		this(new UUID(0L, 0L), "", "", false, null);
	}

	public ResourcePackPushWirePacket(
		UUID id, String url, String hash, boolean required, @Nullable ChatComponent prompt
	) {
		this.id = id;
		this.url = url;
		this.hash = hash;
		this.required = required;
		this.prompt = prompt;
	}

	@Override
	public UUID id() {
		return this.id;
	}

	@Override
	public String url() {
		return this.url;
	}

	@Override
	public String hash() {
		return this.hash;
	}

	@Override
	public boolean required() {
		return this.required;
	}

	@Override
	public @Nullable ChatComponent prompt() {
		return this.prompt;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 765;
	}
}
