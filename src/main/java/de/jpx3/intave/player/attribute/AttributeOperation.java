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

package de.jpx3.intave.player.attribute;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

public enum AttributeOperation {
	ADD_NUMBER(0),
	MULTIPLY_PERCENTAGE(1),
	ADD_PERCENTAGE(2);

	static final StreamCodec<ByteBuf, ByteBuf, AttributeOperation> STREAM_CODEC =
		ByteBufStreamCodecs.INTEGER.beforeAndAfter(AttributeOperation::fromId, AttributeOperation::getId);

	private final int id;

	AttributeOperation(int id) {
		this.id = id;
	}

	public int getId() {
		return this.id;
	}

	public static AttributeOperation fromId(int id) {
		for (AttributeOperation op : values()) {
			if (op.getId() == id) {
				return op;
			}
		}
		throw new IllegalArgumentException("Invalid operation id: " + id);
	}
}
