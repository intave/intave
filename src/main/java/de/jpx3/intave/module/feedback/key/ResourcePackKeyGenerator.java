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

package de.jpx3.intave.module.feedback.key;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.ResourcePackId;
import de.jpx3.intave.packet.contract.immutable.ResourcePackPushPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket;
import de.jpx3.intave.packet.wire.connection.ResourcePackPushWirePacket;
import de.jpx3.intave.user.User;

import java.security.SecureRandom;
import java.util.UUID;

public final class ResourcePackKeyGenerator extends ShortKeyGenerator {
	private static final long MAGIC_LSB_MASK = 0xffffffffffff0000L;
	private static final long UUID_V4_VERSION_MASK = 0x000000000000f000L;
	private static final long UUID_V4_VERSION_BITS = 0x0000000000004000L;
	private static final long UUID_VARIANT_MASK = 0xc000000000000000L;
	private static final long UUID_VARIANT_BITS = 0x8000000000000000L;

	private final long magicMsb;
	private final long magicLsbTag;

	public ResourcePackKeyGenerator() {
		SecureRandom random = new SecureRandom();
		this.magicMsb = (random.nextLong() & ~UUID_V4_VERSION_MASK) | UUID_V4_VERSION_BITS;
		this.magicLsbTag = ((random.nextLong() & MAGIC_LSB_MASK) & ~UUID_VARIANT_MASK) | UUID_VARIANT_BITS;
	}

	@Override
	protected boolean sharesTransactionSequence() {
		return false;
	}

	@Override
	public ResourcePackPushPacket packetFor(User user, long key) {
		UUID id = new UUID(magicMsb, magicLsbTag | Short.toUnsignedLong((short) key));
		return ResourcePackPushWirePacket.of(id, "", "", false, null);
	}

	@Override
	public @Nullable Long keyFromPacket(Packet packet) {
		if (!(packet instanceof ResourcePackPushPacket) && !(packet instanceof ResourcePackStatusPacket)) {
			return null;
		}
		UUID id = ((ResourcePackId) packet).id();
		if (id == null || id.getMostSignificantBits() != magicMsb || (id.getLeastSignificantBits() & MAGIC_LSB_MASK) != magicLsbTag) {
			return null;
		}
		return (long) (short) id.getLeastSignificantBits();
	}

	@Override
	public boolean supportedOn(int protocolVersion) {
		return protocolVersion >= 765;
	}

	@Override
	public int weight() {
		return 1;
	}
}
