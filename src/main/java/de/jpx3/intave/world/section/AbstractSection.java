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

import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import com.sun.management.HotSpotDiagnosticMXBean;
import de.jpx3.intave.block.state.BlockState;

import java.lang.management.ManagementFactory;

abstract class AbstractSection implements Section {
	static final int SIDE = 16;
	static final int VOLUME = SIDE * SIDE * SIDE;
	static final int REFERENCE_BYTES = referenceBytes();

	private volatile int references = 1;
	private long cachedHash;
	private boolean hashValid;

	AbstractSection() {
	}

	AbstractSection(AbstractSection source) {
		source.ensureAccessible();
		cachedHash = source.cachedHash;
		hashValid = source.hashValid;
	}

	abstract BlockState state(int index);

	abstract boolean replace(int index, BlockState state);

	static BlockState requireRegistered(BlockState state) {
		// Section hashes and packed storage require a global ID, even for uniform sections.
		state.globalId();
		return state;
	}

	static int index(int x, int y, int z) {
		if (x < 0 || x >= SIDE || y < 0 || y >= SIDE || z < 0 || z >= SIDE) {
			throw new IndexOutOfBoundsException("Position (" + x + ", " + y + ", " + z + ") outside section");
		}
		return (y * SIDE + z) * SIDE + x;
	}

	@Override
	public BlockState stateAt(int x, int y, int z) {
		ensureAccessible();
		return state(index(x, y, z));
	}

	@Override
	public synchronized void setStateAt(int x, int y, int z, BlockState state) {
		requireMutable();
		if (replace(index(x, y, z), requireRegistered(state))) {
			invalidateHash();
		}
	}

	final void requireMutable() {
		if (!isMutable()) {
			throw new IllegalStateException("Writing requires an exclusively owned section");
		}
	}

	final void invalidateHash() {
		hashValid = false;
	}

	@Override
	public synchronized long hash() {
		ensureAccessible();
		if (!hashValid) {
			// Match PackedIntCube's content hash regardless of storage layout.
			Hasher hasher = Hashing.murmur3_128().newHasher().putInt(SIDE);
			for (int index = 0; index < VOLUME; index++) {
				hasher.putInt(state(index).globalId());
			}
			cachedHash = hasher.hash().asLong();
			hashValid = true;
		}
		return cachedHash;
	}

	@Override
	public boolean identicalTo(Section other) {
		ensureAccessible();
		if (other == this) {
			return true;
		}
		if (other instanceof AbstractSection) {
			AbstractSection section = (AbstractSection) other;
			section.ensureAccessible();
			return sameStates(section);
		}
		if (other == null) {
			return false;
		}
		int index = 0;
		for (int y = 0; y < SIDE; y++) {
			for (int z = 0; z < SIDE; z++) {
				for (int x = 0; x < SIDE; x++) {
					if (state(index++).globalId() != other.stateAt(x, y, z).globalId()) {
						return false;
					}
				}
			}
		}
		return true;
	}

	boolean sameStates(AbstractSection other) {
		for (int index = 0; index < VOLUME; index++) {
			if (state(index) != other.state(index)) {
				return false;
			}
		}
		return true;
	}

	private static int referenceBytes() {
		try {
			if ("32".equals(System.getProperty("sun.arch.data.model"))) {
				return Integer.BYTES;
			}
			HotSpotDiagnosticMXBean vm = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
			if (vm != null && Boolean.parseBoolean(vm.getVMOption("UseCompressedOops").getValue())) {
				return Integer.BYTES;
			}
		} catch (IllegalArgumentException | SecurityException | UnsupportedOperationException | LinkageError unavailable) {
			// Use a conservative estimate when the VM does not expose its reference width.
		}
		return Long.BYTES;
	}

	@Override
	public boolean isMutable() {
		return references == 1;
	}

	@Override
	public int referenceCount() {
		return references;
	}

	@Override
	public synchronized void retain() {
		ensureAccessible();
		references = Math.incrementExact(references);
	}

	@Override
	public synchronized void release() {
		ensureAccessible();
		references--;
	}

	private void ensureAccessible() {
		if (references == 0) {
			throw new IllegalStateException("Section has been released");
		}
	}
}
