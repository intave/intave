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

package de.jpx3.intave.share;

public enum NoteBlockInstrument {
	HARP(393),
	BASEDRUM(393),
	SNARE(393),
	HAT(393),
	BASS(393),
	FLUTE(393),
	BELL(393),
	GUITAR(393),
	CHIME(393),
	XYLOPHONE(393),
	IRON_XYLOPHONE(477),
	COW_BELL(477),
	DIDGERIDOO(477),
	BIT(477),
	BANJO(477),
	PLING(477),
	TRUMPET(775),
	TRUMPET_EXPOSED(775),
	TRUMPET_OXIDIZED(775),
	TRUMPET_WEATHERED(775),
	ZOMBIE(761),
	SKELETON(761),
	CREEPER(761),
	DRAGON(761),
	WITHER_SKELETON(761),
	PIGLIN(761),
	CUSTOM_HEAD(761)

	;

	private final int firstProtocol;

	NoteBlockInstrument(int firstProtocol) {
		this.firstProtocol = firstProtocol;
	}

	public boolean isAvailableIn(int protocol) {
		return firstProtocol <= protocol;
	}
}
