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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.block.type.Material.*;
import static de.jpx3.intave.version.ProtocolVersions.*;

final class BlockOrder {
	private final List<Material> blocks = new ArrayList<>(Arrays.asList(Material.values()));

	static List<Material> forProtocol(int protocol) {
		BlockOrder order = new BlockOrder();
		// Undo moves newest first, while all range endpoints and anchors are still present.
		if (protocol < VER_26_3) {
			order.moveBefore(SMOOTH_STONE_SLAB, SANDSTONE_SLAB);
			order.moveBefore(PURPUR_SLAB, SMOOTH_STONE);
		}
		if (protocol < VER_26_2) {
			order.restoreCopperOrderBefore26_2();
			order.moveBefore(POINTED_DRIPSTONE, DRIPSTONE_BLOCK);
		}
		if (protocol < VER_1_20_3) {
			order.moveBefore(PUMPKIN, NETHERRACK);
			order.reverse(COPPER_BLOCK, OXIDIZED_COPPER);
		}
		if (protocol < VER_1_14) {
			order.restoreOrderBefore1_14();
		}
		order.blocks.removeIf(material -> !material.isInFlattenedRegistry(protocol));
		return order.blocks;
	}

	private void restoreCopperOrderBefore26_2() {
		moveRangeBefore(WAXED_COPPER_BLOCK, WAXED_OXIDIZED_COPPER, WAXED_CUT_COPPER_SLAB);
		moveRangeBefore(WAXED_CUT_COPPER, WAXED_OXIDIZED_CUT_COPPER, WAXED_CUT_COPPER_SLAB);
		moveRangeBefore(WAXED_CUT_COPPER_STAIRS, WAXED_OXIDIZED_CUT_COPPER_STAIRS, WAXED_CUT_COPPER_SLAB);

		reverse(CUT_COPPER, OXIDIZED_CUT_COPPER);
		reverse(CHISELED_COPPER, OXIDIZED_CHISELED_COPPER);
		reverse(WAXED_CHISELED_COPPER, WAXED_OXIDIZED_CHISELED_COPPER);
		reverse(CUT_COPPER_STAIRS, OXIDIZED_CUT_COPPER_STAIRS);
		reverse(CUT_COPPER_SLAB, OXIDIZED_CUT_COPPER_SLAB);
		reverse(WAXED_CUT_COPPER, WAXED_OXIDIZED_CUT_COPPER);
		reverse(WAXED_CUT_COPPER_STAIRS, WAXED_OXIDIZED_CUT_COPPER_STAIRS);
		reverse(WAXED_CUT_COPPER_SLAB, WAXED_OXIDIZED_CUT_COPPER_SLAB);

		swap(WAXED_EXPOSED_COPPER, WAXED_WEATHERED_COPPER);
		swap(WEATHERED_COPPER_DOOR, OXIDIZED_COPPER_DOOR);
		swap(WAXED_WEATHERED_COPPER_DOOR, WAXED_OXIDIZED_COPPER_DOOR);
		swap(WEATHERED_COPPER_TRAPDOOR, OXIDIZED_COPPER_TRAPDOOR);
		swap(WAXED_WEATHERED_COPPER_TRAPDOOR, WAXED_OXIDIZED_COPPER_TRAPDOOR);
	}

	private void restoreOrderBefore1_14() {
		moveRangeBefore(INFESTED_STONE, INFESTED_CHISELED_STONE_BRICKS, STONE_BRICKS);
		moveRangeBefore(DEAD_TUBE_CORAL_WALL_FAN, HORN_CORAL_WALL_FAN, DEAD_TUBE_CORAL_FAN);
		swap(SKELETON_SKULL, SKELETON_WALL_SKULL);
		swap(WITHER_SKELETON_SKULL, WITHER_SKELETON_WALL_SKULL);
		swap(ZOMBIE_HEAD, ZOMBIE_WALL_HEAD);
		swap(PLAYER_HEAD, PLAYER_WALL_HEAD);
		swap(CREEPER_HEAD, CREEPER_WALL_HEAD);
		swap(DRAGON_HEAD, DRAGON_WALL_HEAD);
	}

	private void moveBefore(Material material, Material anchor) {
		blocks.remove(material);
		blocks.add(blocks.indexOf(anchor), material);
	}

	private void moveRangeBefore(Material first, Material last, Material anchor) {
		List<Material> range = range(first, last);
		List<Material> moved = new ArrayList<>(range);
		range.clear();
		blocks.addAll(blocks.indexOf(anchor), moved);
	}

	private void reverse(Material first, Material last) {
		Collections.reverse(range(first, last));
	}

	private List<Material> range(Material first, Material last) {
		return blocks.subList(blocks.indexOf(first), blocks.indexOf(last) + 1);
	}

	private void swap(Material first, Material second) {
		Collections.swap(blocks, blocks.indexOf(first), blocks.indexOf(second));
	}
}
