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

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import org.openjdk.jmh.annotations.*;

import java.util.Random;
import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 2, jvmArgsAppend = {"-Xms512m", "-Xmx512m"})
public class VirtualSectionBenchmark {
	private static final BlockState STONE = Blocks.get(Material.STONE).defaultBlockState();

	public enum Storage {
		O1, O2, O3, O4
	}

	public enum Arrangement {
		CLUSTERED, SHUFFLED
	}

	@Param
	public Storage storage;

	@Param
	public Arrangement arrangement;

	@Param({"1", "2", "16", "256", "512"})
	public int distinctStates;

	private final BlockState[] changes = new BlockState[4096];
	private Section section;
	private Section equalSection;
	private int cursor;

	@Setup
	public void setUp() {
		Section source = storage == Storage.O2 ? new O2Section() : new O1Section();
		BlockState[] states = states();
		// Keep all states live during writes without creating duplicate halves for Zstandard.
		Random random = new Random(1579);
		int[] lower = slots(random);
		int[] upper = slots(random);
		for (int index = 0; index < lower.length; index++) {
			int slot = lower[index];
			int x = index & 15;
			int y = index >> 8;
			int z = (index >> 4) & 15;
			source.setStateAt(x, y, z, states[slot]);
			source.setStateAt(x, y + 8, z, states[upper[upper.length - 1 - index]]);
			changes[index] = states[(slot + 1) % distinctStates];
			changes[index + 2048] = states[slot];
		}
		section = switch (storage) {
			case O1, O2 -> source;
			case O3 -> O3Section.from(source);
			case O4 -> O4Section.from(source);
		};
		equalSection = section.mutableCopy();
		if (!section.identicalTo(source) || !section.identicalTo(equalSection) || section.hash() != equalSection.hash()) {
			throw new AssertionError("Section copy differs from the original");
		}
	}

	private int[] slots(Random random) {
		int[] slots = new int[2048];
		for (int i = 0; i < slots.length; i++) {
			int position = arrangement == Arrangement.CLUSTERED ? i : random.nextInt(i + 1);
			slots[i] = slots[position];
			slots[position] = i * distinctStates / slots.length;
		}
		return slots;
	}

	public static void main(String[] args) {
		System.out.println("arrangement,distinctStates,storage,payloadBytes");
		for (Arrangement arrangement : Arrangement.values()) {
			for (int count : new int[]{1, 2, 16, 256, 512}) {
				for (Storage storage : Storage.values()) {
					VirtualSectionBenchmark benchmark = new VirtualSectionBenchmark();
					benchmark.arrangement = arrangement;
					benchmark.distinctStates = count;
					benchmark.storage = storage;
					benchmark.setUp();
					System.out.printf("%s,%d,%s,%d%n", arrangement, count, storage, benchmark.section.byteSize());
				}
			}
		}
	}

	private BlockState[] states() {
		if (distinctStates < 1 || distinctStates > 2048) {
			throw new IllegalArgumentException("Expected 1 to 2048 states");
		}
		if (distinctStates <= 2) {
			return new BlockState[]{Blocks.AIR.defaultBlockState(), STONE};
		}
		BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
		int count = 0;
		while (registry.hasStateId(count)) {
			count++;
		}
		BlockState[] states = new BlockState[distinctStates];
		for (int i = 0; i < states.length; i++) {
			states[i] = registry.stateById(i * (count - 1) / (distinctStates - 1));
		}
		return states;
	}

	@Benchmark
	public BlockState read() {
		int index = cursor++ * 1579 & 4095;
		return section.stateAt(index & 15, index >> 8, (index >> 4) & 15);
	}

	@State(Scope.Thread)
	public static class WorkingSet {
		@Param({"1", "1024", "8192"})
		public int sectionCount;

		private Section[] sections;
		private int random = 1579;

		@Setup
		public void setUp(VirtualSectionBenchmark source) {
			if (Integer.bitCount(sectionCount) != 1 || sectionCount <= 0) {
				throw new IllegalArgumentException("Expected a power of two for the number of sections");
			}
			sections = new Section[sectionCount];
			for (int index = 0; index < sectionCount; index++) {
				sections[index] = switch (source.storage) {
					case O1, O2 -> source.section.mutableCopy();
					case O3 -> O3Section.from(source.section);
					case O4 -> O4Section.from(source.section);
				};
			}
		}
	}

	@Benchmark
	public BlockState randomRead(WorkingSet set) {
		int bits = set.random;
		bits ^= bits << 13;
		bits ^= bits >>> 17;
		bits ^= bits << 5;
		set.random = bits;
		Section target = set.sections[(bits >>> 12) & (set.sections.length - 1)];
		return target.stateAt(bits & 15, (bits >>> 8) & 15, (bits >>> 4) & 15);
	}

	@Benchmark
	public void write() {
		if (distinctStates == 1) {
			// Alternate between a uniform section and a single changed cell.
			section.setStateAt(0, 0, 0, (cursor++ & 1) == 0 ? STONE : Blocks.AIR.defaultBlockState());
			return;
		}
		int index = cursor++ * 1579 & 4095;
		section.setStateAt(index & 15, (index >> 8) & 7, (index >> 4) & 15, changes[index]);
	}

	@Benchmark
	public long hashAfterWrite() {
		write();
		return section.hash();
	}

	@Benchmark
	public boolean compareEqual() {
		return section.identicalTo(equalSection);
	}

	@Benchmark
	public Section copy() {
		return section.mutableCopy();
	}
}
