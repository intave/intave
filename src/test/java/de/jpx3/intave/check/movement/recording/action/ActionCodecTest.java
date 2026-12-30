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

package de.jpx3.intave.check.movement.recording.action;

import de.jpx3.intave.block.tick.piston.PistonMovement;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.module.test.record.TickRange;
import de.jpx3.intave.module.test.record.action.*;
import de.jpx3.intave.share.*;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ActionCodecTest {
	@Test
	void preservesPistonGeometryAndOrderBetweenIdleTickEnds() {
		var base = new BlockPosition(-214, 65, 220);
		var slime = new PistonMovement.MovedBlock(base.east(2),
			List.of(new BoundingBox(0, 0, 0, 1, 1, 1)), true, false);
		var slab = new PistonMovement.MovedBlock(base.east(2).up(),
			List.of(new BoundingBox(0, 0, 0, 1, 0.5, 1)), false, false);
		var piston = new PistonMovement(base, Direction.EAST, false, List.of(slime, slab));
		List<Action> actions = List.of(new ClientTickEndAction(7), new PistonAction(7, piston),
			new ClientTickEndAction(7));
		ByteBuf buffer = Unpooled.buffer();
		try {
			Action.LIST_STREAM_CODEC.encode(buffer, actions);
			assertEquals(actions, Action.LIST_STREAM_CODEC.decode(buffer));
			assertEquals(0, buffer.readableBytes());
		} finally {
			buffer.release();
		}
	}

	@Test
	void readsPackedBlockPositionsFromUnversionedActionLists() {
		PistonSlimeAction piston = new PistonSlimeAction(
			Direction.UP,
			List.of(new BlockPosition(-214, 65, 220)),
			TickRange.betweenInclusive(3, 5)
		);
		ShulkerBoxAction shulker = new ShulkerBoxAction(
			new BlockPosition(7, -64, -9),
			Direction.EAST,
			true,
			TickRange.betweenInclusive(6, 8)
		);
		ByteBuf buffer = Unpooled.buffer();
		try {
			ByteBufStreamCodecs.INTEGER.encode(buffer, 2);
			encodeLegacyPistonAction(buffer, piston);
			encodeLegacyShulkerAction(buffer, shulker);

			assertEquals(List.of(piston, shulker), Action.LIST_STREAM_CODEC.decode(buffer));
			assertEquals(0, buffer.readableBytes());
		} finally {
			buffer.release();
		}
	}

	@Test
	void writesVersionedActionLists() {
		ShulkerBoxAction expected = new ShulkerBoxAction(
			new BlockPosition(-214, 65, 220),
			Direction.NORTH,
			false,
			TickRange.betweenInclusive(9, 11)
		);
		ByteBuf buffer = Unpooled.buffer();
		try {
			Action.LIST_STREAM_CODEC.encode(buffer, List.of(expected));

			assertEquals(Integer.MIN_VALUE, buffer.readInt());
			assertEquals(2, buffer.readInt());
			assertEquals(1, buffer.readInt());
			buffer.readerIndex(0);
			assertEquals(List.of(expected), Action.LIST_STREAM_CODEC.decode(buffer));
			assertEquals(0, buffer.readableBytes());
		} finally {
			buffer.release();
		}
	}

	private static void encodeLegacyPistonAction(ByteBuf buffer, PistonSlimeAction action) {
		ByteBufStreamCodecs.STRING.encode(buffer, "PISTON_SLIME");
		ByteBufStreamCodecs.INTEGER.encode(buffer, action.direction().getIndex());
		ByteBufStreamCodecs.INTEGER.encode(buffer, action.slimeSources().size());
		for (BlockPosition position : action.slimeSources()) {
			BlockPosition.LEGACY_STREAM_CODEC.encode(buffer, position);
		}
		TickRange.STREAM_CODEC.encode(buffer, action.tickRange());
	}

	private static void encodeLegacyShulkerAction(ByteBuf buffer, ShulkerBoxAction action) {
		ByteBufStreamCodecs.STRING.encode(buffer, "SHULKER_BOX");
		BlockPosition.LEGACY_STREAM_CODEC.encode(buffer, action.position());
		ByteBufStreamCodecs.INTEGER.encode(buffer, action.direction().getIndex());
		ByteBufStreamCodecs.BOOLEAN.encode(buffer, action.opening());
		TickRange.STREAM_CODEC.encode(buffer, action.tickRange());
	}

	@Test
	void preservesItemUsePacketActions() {
		ItemUsePacketAction[] actions = {
			ItemUsePacketAction.useItem(PlayerHand.MAIN_HAND, 4),
			ItemUsePacketAction.useItem(PlayerHand.OFF_HAND, 5),
			ItemUsePacketAction.releaseUseItem(6),
			ItemUsePacketAction.heldItemSlot(7, 7),
			ItemUsePacketAction.completeItemUse(8)
		};
		for (ItemUsePacketAction action : actions) {
			ByteBuf buffer = Unpooled.buffer();
			try {
				Action.STREAM_CODEC.encode(buffer, action);
				assertEquals(action, Action.STREAM_CODEC.decode(buffer));
				assertEquals(0, buffer.readableBytes());
			} finally {
				buffer.release();
			}
		}
	}

	@Test
	void preservesActiveItemReplacementActions() {
		ActiveItemReplacementAction action = ActiveItemReplacementAction.at(
			Material.WOODEN_SWORD, 8
		);
		ByteBuf buffer = Unpooled.buffer();
		try {
			Action.STREAM_CODEC.encode(buffer, action);
			ActiveItemReplacementAction translated = ActiveItemReplacementAction.at(Material.AIR, MinecraftKey.withDefaultNamespace("shield"), 9);
			Action.STREAM_CODEC.encode(buffer, translated);
			assertEquals(action, Action.STREAM_CODEC.decode(buffer));
			assertEquals(translated, Action.STREAM_CODEC.decode(buffer));
			assertEquals(0, buffer.readableBytes());
		} finally {
			buffer.release();
		}
	}

	@Test
	void readsLegacyAttackPayloadWithoutConsumingTheNextAction() {
		ByteBuf buffer = Unpooled.buffer();
		try {
			// Original wire format: the action name followed by exactly two longs.
			ByteBufStreamCodecs.STRING.encode(buffer, "ATTACK_REDUCTION");
			buffer.writeLong(3).writeLong(4);
			ReceiveVelocity next = new ReceiveVelocity(new Motion(1, 2, 3), new TickRange(4, 6));
			Action.STREAM_CODEC.encode(buffer, next);
			AttackReduction attack = assertInstanceOf(AttackReduction.class, Action.STREAM_CODEC.decode(buffer));
			assertEquals(new TickRange(3, 4), attack.tickRange());
			assertTrue(attack.mandatory());
			assertFalse(attack.lastActiveInTick());
			assertEquals(next, Action.STREAM_CODEC.decode(buffer));
			assertEquals(0, buffer.readableBytes());
		} finally {
			buffer.release();
		}
	}

	@Test
	void writesVersionedAttacksAndPreservesEveryFlagCombination() {
		for (boolean last : new boolean[]{false, true}) {
			for (boolean mandatory : new boolean[]{false, true}) {
				ByteBuf buffer = Unpooled.buffer();
				try {
					AttackReduction attack = new AttackReduction(last, mandatory, new TickRange(17, 19));
					Action.STREAM_CODEC.encode(buffer, attack);
					assertEquals("ATTACK_REDUCTION_V2", ByteBufStreamCodecs.STRING.decode(buffer));
					buffer.readerIndex(0);
					assertEquals(attack, Action.STREAM_CODEC.decode(buffer));
					assertEquals(0, buffer.readableBytes());
				} finally {
					buffer.release();
				}
			}
		}
	}

	@Test
	public void testReceiveVelocity() {
		ReceiveVelocity receiveVelocity = new ReceiveVelocity(Motion.random(), TickRange.random());

		ByteBuf buf = Unpooled.buffer();
		StreamCodec<ByteBuf, ByteBuf, Action> actionCodec = Action.STREAM_CODEC;

		actionCodec.encode(buf, receiveVelocity);
		Action reconstructed = actionCodec.decode(buf);

		assertInstanceOf(ReceiveVelocity.class, reconstructed);
		assertEquals(receiveVelocity, reconstructed);
	}

	@Test
	void testAttackReduction() {
		AttackReduction reduction = new AttackReduction(
			true, true, TickRange.betweenExclusive(3, 4)
		);

		ByteBuf buffer = Unpooled.buffer();
		try {
			Action.STREAM_CODEC.encode(buffer, reduction);
			Action reconstructed = Action.STREAM_CODEC.decode(buffer);

			assertInstanceOf(AttackReduction.class, reconstructed);
			assertEquals(reduction, reconstructed);
			assertTrue(((AttackReduction) reconstructed).lastActiveInTick());
			assertTrue(((AttackReduction) reconstructed).mandatory());
		} finally {
			buffer.release();
		}
	}
}
