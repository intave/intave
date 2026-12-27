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

import com.google.gson.Gson;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.resource.Resources;
import org.openjdk.jmh.annotations.*;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/** Supply a gzipped Grim world export with -p capture=path. The default workload excludes singleton sections. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 2, jvmArgsAppend = {"-Xms512m", "-Xmx1024m"})
public class WorldSectionBenchmark {
	public enum Storage {
		O2, TILED
	}

	@Param
	public Storage storage;

	@Param({""})
	public String capture;

	@Param({"true"})
	public boolean mixedOnly;

	private Section[] sections;
	private BlockState stone;
	private int random = 1579;
	private int current;
	private int cursor;
	private Section neighborhood;
	private int originX;
	private int originY;
	private int originZ;

	@Setup
	public void setUp() throws IOException {
		Export world = Export.load(capture);
		BlockRegistry registry = Blocks.forProtocol(world.blockProtocol);
		stone = registry.get(Material.STONE).defaultBlockState();
		for (var entry : world.stateNames.entrySet()) {
			BlockState state = registry.stateById(entry.getKey());
			if (!state.toString().equalsIgnoreCase(entry.getValue())) {
				throw new IllegalArgumentException("Unexpected state for " + entry.getKey() + " in protocol " + world.blockProtocol);
			}
		}

		List<Section> loaded = new ArrayList<>();
		long bytes = 0;
		for (Column column : world.columns) {
			for (Integer reference : column.sectionIndices) {
				if (reference == null) {
					continue;
				}
				StoredSection stored = world.sections[reference];
				if (mixedOnly && stored.stateId != null) {
					continue;
				}
				O1Section original = stored.unpack(registry);
				Section section = switch (storage) {
					case O2 -> toO2(original);
					case TILED -> TiledSection.from(original);
				};
				if (!original.identicalTo(section) || original.hash() != section.hash()) {
					throw new AssertionError("Section " + reference + " differs from the export");
				}
				loaded.add(section);
				bytes += section.byteSize();
			}
		}
		if (loaded.isEmpty()) {
			throw new IllegalArgumentException("No matching sections");
		}
		sections = loaded.toArray(Section[]::new);
		System.out.printf("%s sections=%d payloadBytes=%d%n", storage, sections.length, bytes);
	}

	private O2Section toO2(O1Section source) {
		O2Section result = new O2Section(source.state(0));
		for (int index = 1; index < AbstractSection.VOLUME; index++) {
			result.replace(index, source.state(index));
		}
		return result;
	}

	private int nextRandom() {
		int bits = random;
		bits ^= bits << 13;
		bits ^= bits >>> 17;
		bits ^= bits << 5;
		random = bits;
		return bits;
	}

	private Section pick(int bits) {
		int index = (int) (((long) (bits >>> 1) * sections.length) >>> 31);
		return sections[index];
	}

	@Benchmark
	public BlockState randomRead() {
		int bits = nextRandom();
		return pick(bits).stateAt(bits & 15, bits >>> 8 & 15, bits >>> 4 & 15);
	}

	@Benchmark
	public BlockState localRead() {
		if ((cursor++ & 255) == 0) {
			if (++current == sections.length) {
				current = 0;
			}
		}
		int bits = nextRandom();
		return sections[current].stateAt(bits & 15, bits >>> 8 & 15, bits >>> 4 & 15);
	}

	@Benchmark
	public BlockState neighborhoodRead() {
		int cell = cursor++ & 7;
		if (cell == 0) {
			neighborhood = pick(nextRandom());
			int bits = nextRandom();
			originX = (bits & 255) * 15 >>> 8;
			originY = (bits >>> 8 & 255) * 15 >>> 8;
			originZ = (bits >>> 16 & 255) * 15 >>> 8;
		}
		return neighborhood.stateAt(originX + (cell & 1), originY + (cell >>> 2), originZ + (cell >>> 1 & 1));
	}

	@Benchmark
	@OperationsPerInvocation(2)
	public void editAndRestore() {
		int bits = nextRandom();
		Section section = pick(bits);
		int x = bits & 15;
		int y = bits >>> 8 & 15;
		int z = bits >>> 4 & 15;
		BlockState original = section.stateAt(x, y, z);
		BlockState air = Blocks.AIR.defaultBlockState();
		section.setStateAt(x, y, z, original == air ? stone : air);
		section.setStateAt(x, y, z, original);
	}

	@Benchmark
	public Section copy() {
		return pick(nextRandom()).mutableCopy();
	}

	private record Column(Integer[] sectionIndices) {
	}

	private record StoredSection(Integer stateId, int[] stateIds) {
		O1Section unpack(BlockRegistry registry) {
			if (stateId != null) {
				return new O1Section(registry.stateById(stateId));
			}
			if (stateIds == null || stateIds.length != AbstractSection.VOLUME) {
				throw new IllegalArgumentException("Expected 4096 wire state IDs");
			}
			O1Section result = new O1Section();
			for (int index = 0; index < stateIds.length; index++) {
				result.replace(index, registry.stateById(stateIds[index]));
			}
			return result;
		}
	}

	private record Export(int formatVersion, int blockProtocol, Column[] columns, StoredSection[] sections, Map<Integer, String> stateNames) {
		static Export load(String path) throws IOException {
			if (path.isEmpty()) {
				throw new IllegalArgumentException("Provide a world export using -p capture=path");
			}
			try (var input = Resources.resourceFromFile(new File(path)).read();
			     var gzip = new GZIPInputStream(input, 65536);
			     var reader = new InputStreamReader(gzip, StandardCharsets.UTF_8)) {
				Export world = new Gson().fromJson(reader, Export.class);
				if (world.formatVersion != 1) {
					throw new IllegalArgumentException("Unsupported export format " + world.formatVersion);
				}
				return world;
			}
		}
	}
}
