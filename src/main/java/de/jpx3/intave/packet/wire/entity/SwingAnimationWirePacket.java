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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.SwingAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityAnimationPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.EntityAnimation;
import de.jpx3.intave.share.PlayerHand;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.enumCodec;
import static de.jpx3.intave.packet.contract.PacketType.Server.ANIMATION;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_26_3;

public final class SwingAnimationWirePacket implements SwingAnimationPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, SwingAnimationWirePacket> STREAM_CODEC = StreamCodec.compound(
		VARINT, SwingAnimationWirePacket::entityId,
		enumCodec(PlayerHand.values()), SwingAnimationWirePacket::hand,
		enumCodec(Animation.values()), SwingAnimationWirePacket::animation,
		VARINT, SwingAnimationWirePacket::duration,
		SwingAnimationWirePacket::new
	);

	private final int entityId;
	private final PlayerHand hand;
	private final Animation animation;
	private final int duration;

	public SwingAnimationWirePacket() {
		this(0, PlayerHand.MAIN_HAND, Animation.WHACK, 6);
	}

	private SwingAnimationWirePacket(int entityId, PlayerHand hand, Animation animation, int duration) {
		this.entityId = entityId;
		this.hand = hand;
		this.animation = animation;
		this.duration = duration;
	}

	public static Packet mainHand(int protocol, int entityId) {
		if (protocol >= VER_26_3) {
			return new SwingAnimationWirePacket(entityId, PlayerHand.MAIN_HAND, Animation.WHACK, 6);
		}
		MutableEntityAnimationPacket packet = WirePackets.createPlayPacket(ANIMATION, protocol);
		packet.setEntityId(entityId);
		packet.setAnimation(EntityAnimation.SWING);
		return packet;
	}

	@Override
	public int entityId() {
		return entityId;
	}

	@Override
	public PlayerHand hand() {
		return hand;
	}

	@Override
	public Animation animation() {
		return animation;
	}

	@Override
	public int duration() {
		return duration;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol >= VER_26_3;
	}
}
