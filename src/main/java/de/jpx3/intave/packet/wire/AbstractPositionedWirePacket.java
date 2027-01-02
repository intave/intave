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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.contract.mutable.MutablePositioned;
import de.jpx3.intave.share.Position;

public abstract class AbstractPositionedWirePacket extends AbstractMutable implements MutablePositioned {
	protected Position position;

	protected AbstractPositionedWirePacket(@Nullable Position position) {
		this.position = position;
	}

	@Override
	public final Position position() {
		return position == null ? null : position.immutable();
	}

	@Override
	public final Position mutablePosition() {
		if (position != null) {
			setPosition(position.mutable());
		}
		return position;
	}

	@Override
	public final void setPosition(Position value) {
		markMutated();
		position = value;
	}
}
