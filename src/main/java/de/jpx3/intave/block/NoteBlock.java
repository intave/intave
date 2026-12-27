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

package de.jpx3.intave.block;

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.NoteBlockInstrument;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_14;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_3;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_1_1;

public final class NoteBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(0.8F).build();

	static boolean appliesTo(Material material) {
		return material == Material.NOTE_BLOCK;
	}

	NoteBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.isLegacy()) {
			return;
		}
		if (builder.protocolVersion() >= VER_26_1_1) {
			builder.add(NOTEBLOCK_INSTRUMENT, NoteBlockInstrument.HARP);
		} else if (builder.protocolVersion() >= VER_1_19_3) {
			builder.add(NOTEBLOCK_INSTRUMENT_761, NoteBlockInstrument.HARP);
		} else if (builder.protocolVersion() >= VER_1_14) {
			builder.add(NOTEBLOCK_INSTRUMENT_477, NoteBlockInstrument.HARP);
		} else {
			builder.add(NOTEBLOCK_INSTRUMENT_393, NoteBlockInstrument.HARP);
		}
		builder.add(NOTE, 0);
		builder.add(POWERED, false);
	}
}
