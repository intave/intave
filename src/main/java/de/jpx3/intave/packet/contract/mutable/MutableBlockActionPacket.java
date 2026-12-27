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

package de.jpx3.intave.packet.contract.mutable;

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.packet.contract.immutable.BlockActionPacket;

public interface MutableBlockActionPacket extends BlockActionPacket, MutableBlockAddressed, Mutable {
	void setBlockType(Material blockType);

	void setAction(int action);

	void setData(int data);
}
