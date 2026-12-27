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

package de.jpx3.intave.block.state;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.StateDefinition;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.state.property.Property;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.DoubleBlockHalf;
import de.jpx3.intave.share.DripstoneThickness;
import de.jpx3.intave.share.Half;
import de.jpx3.intave.share.NoteBlockInstrument;
import de.jpx3.intave.share.PotentSulfurState;
import de.jpx3.intave.share.RailShape;
import de.jpx3.intave.share.SlabType;
import de.jpx3.intave.share.StairsShape;
import de.jpx3.intave.share.WallSide;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockStatePropertiesTest {
	@Test
	void fixturesUseTheExactPropertyFieldName() throws ReflectiveOperationException {
		for (Property<?> property : BlockStateTables.properties()) {
			String name = BlockStateTables.fieldName(property);
			assertSame(property, BlockStateProperties.class.getField(name).get(null));
			assertSame(property, BlockStateTables.property(name));
			assertThrows(UnsupportedOperationException.class, () -> property.possibleValues().clear());
		}
	}

	@Test
	void wallUsesTheExactPropertyDefinition() {
		var wall = Blocks.get(Material.COBBLESTONE_WALL);
		var state = wall.defaultBlockState().withProperty(NORTH_WALL, WallSide.LOW).withProperty(UP, false);
		assertSame(WallSide.LOW, state.property(NORTH_WALL));
		assertEquals(false, state.property(UP));
		assertNull(state.property(NORTH));
		assertThrows(UnsupportedOperationException.class, () -> state.properties().clear());
		assertThrows(IllegalArgumentException.class, () -> state.withProperty(NORTH, true));
	}

	@Test
	void rejectsUnknownFieldsAndConflictingDefinitions() {
		assertThrows(IllegalStateException.class, () -> BlockStateTables.property("UNKNOWN"));
		assertThrows(IllegalStateException.class, () -> BlockStateTables.property("north"));
		assertThrows(IllegalArgumentException.class, () -> new StateDefinition().add(NORTH, NORTH_WALL));
		assertThrows(IllegalArgumentException.class, () -> new StateDefinition().add(AGE_7, 8));
	}

	@Test
	void matchesEveryPropertyInRegistryOrder() {
		Set<Property<?>> found = new HashSet<>();
		for (int tableId : new HashSet<>(BlockStateTables.INDEX.values())) {
			BlockRegistry registry = Blocks.forProtocol(tableId);
			JsonObject table = BlockStateTables.table(tableId);
			boolean legacy = table.get("legacy").getAsBoolean();
			for (JsonElement element : table.getAsJsonArray(legacy ? "states" : "blocks")) {
				var row = element.getAsJsonArray();
				BlockState state = registry.stateById(row.get(0).getAsInt());
				List<String> fields = legacy
					? List.copyOf(BlockStateTables.decodedProperties(tableId, row).keySet())
					: row.get(2).getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList();
				assertEquals(fields, state.properties().keySet().stream().map(BlockStateTables::fieldName).toList());
				found.addAll(state.properties().keySet());
			}
		}
		assertEquals(Set.copyOf(BlockStateTables.properties()), found);
	}

	@Test
	void distinguishesNamesSharedByDifferentDomains() {
		assertSame(NORTH, BlockStateTables.property("NORTH"));
		assertSame(NORTH_WALL, BlockStateTables.property("NORTH_WALL"));
		assertSame(NORTH_REDSTONE, BlockStateTables.property("NORTH_REDSTONE"));
		assertTrue(AGE_3.parse("4").isEmpty());
		assertEquals(4, AGE_7.parse("4").orElseThrow());
		assertEquals(Direction.Axis.X_AXIS, HORIZONTAL_AXIS.parse("x").orElseThrow());
		assertTrue(HORIZONTAL_AXIS.parse("y").isEmpty());
		assertTrue(FACING_HOPPER.parse("up").isEmpty());
		assertTrue(NOTEBLOCK_INSTRUMENT_761.parse("trumpet").isEmpty());
		assertEquals(NoteBlockInstrument.TRUMPET, NOTEBLOCK_INSTRUMENT.parse("trumpet").orElseThrow());
	}

	@Test
	void resolvesRegistryValuesToTheEnumsUsedByBlockLogic() {
		assertSame(DripstoneThickness.TIP_MERGE, SPELEOTHEM_THICKNESS.parse("tip_merge").orElseThrow());
		assertSame(PotentSulfurState.ERUPTING, POTENT_SULFUR_STATE.parse("erupting").orElseThrow());
		assertSame(StairsShape.INNER_LEFT, STAIRS_SHAPE.parse("inner_left").orElseThrow());
		assertSame(RailShape.EAST_WEST, RAIL_SHAPE_STRAIGHT.parse("east_west").orElseThrow());
		assertTrue(RAIL_SHAPE_STRAIGHT.parse("south_east").isEmpty());
		assertSame(Half.TOP, HALF.parse("top").orElseThrow());
		assertSame(SlabType.DOUBLE, SLAB_TYPE.parse("double").orElseThrow());
		assertTrue(HALF.parse("double").isEmpty());
		DoubleBlockHalf upper = DOUBLE_BLOCK_HALF.parse("upper").orElseThrow();
		assertTrue(upper.matches(Map.of("half", "UPPER")));
		assertTrue(upper.matches(Map.of("half", "upper")));
		assertFalse(upper.matches(Map.of("half", "lower")));
		assertFalse(upper.matches(Map.of()));
	}

	@Test
	void distinguishesBlockSpecificRanges() {
		assertTrue(DISTANCE.parse("0").isEmpty());
		assertEquals(0, STABILITY_DISTANCE.parse("0").orElseThrow());
		assertTrue(LEVEL_CAULDRON.parse("0").isEmpty());
		assertEquals(0, LEVEL_CAULDRON_WITH_EMPTY.parse("0").orElseThrow());
		assertEquals(8, LEVEL_COMPOSTER.parse("8").orElseThrow());
		assertTrue(LEVEL_COMPOSTER.parse("9").isEmpty());
		assertEquals(15, LEVEL.parse("15").orElseThrow());
	}

	@Test
	void parsesAndRoundTripsEveryAllowedValue() {
		ByteBuf buffer = Unpooled.buffer();
		try {
			for (Property<?> property : BlockStateTables.properties()) {
				checkValues(property, buffer);
			}
		} finally {
			buffer.release();
		}
	}

	private static <T extends Comparable<T>> void checkValues(Property<T> property, ByteBuf buffer) {
		var codec = property.codec();
		for (T value : property.possibleValues()) {
			assertEquals(value, property.parse(property.valueName(value)).orElseThrow());
			codec.encode(buffer, value);
			assertEquals(value, codec.decode(buffer));
			assertFalse(buffer.isReadable());
		}
	}
}
