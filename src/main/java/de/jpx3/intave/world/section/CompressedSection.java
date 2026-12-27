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

package de.jpx3.intave.world.section;

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.world.section.EncodedStates.Encoder;

abstract class CompressedSection extends AbstractSection {
	private static final ThreadLocal<Encoder> ENCODER = ThreadLocal.withInitial(Encoder::new);

	private final boolean useZstd;
	private BlockState uniformState;
	private EncodedStates encoded;

	CompressedSection(BlockState initialState, boolean useZstd) {
		this.useZstd = useZstd;
		uniformState = requireRegistered(initialState);
	}

	CompressedSection(CompressedSection source) {
		super(source);
		useZstd = source.useZstd;
		uniformState = source.uniformState;
		encoded = source.encoded;
	}

	CompressedSection(Section source, boolean useZstd) {
		this.useZstd = useZstd;
		Encoder encoder = ENCODER.get();
		encoder.read(source);
		store(encoder);
	}

	private void store(Encoder encoder) {
		EncodedStates result = encoder.encode(useZstd);
		uniformState = result == null ? encoder.firstState() : null;
		encoded = result;
	}

	@Override
	final BlockState state(int index) {
		return encoded == null ? uniformState : encoded.state(index);
	}

	@Override
	final boolean replace(int index, BlockState state) {
		if (state(index) == state) {
			return false;
		}
		Encoder encoder = ENCODER.get();
		if (encoded == null) {
			encoder.fill(uniformState);
		} else {
			encoder.read(encoded);
		}
		encoder.set(index, state);
		store(encoder);
		return true;
	}

	@Override
	final boolean sameStates(AbstractSection other) {
		if (other instanceof CompressedSection) {
			CompressedSection section = (CompressedSection) other;
			if (encoded == null || section.encoded == null) {
				return uniformState == section.uniformState;
			}
			return encoded.sameStates(section.encoded);
		}
		return super.sameStates(other);
	}

	@Override
	public final int byteSize() {
		return encoded == null ? REFERENCE_BYTES : encoded.byteSize();
	}
}
