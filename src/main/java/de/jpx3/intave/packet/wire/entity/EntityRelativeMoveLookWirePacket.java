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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.Rotated;
import de.jpx3.intave.packet.contract.mutable.MutableEntityRelativeMoveLookPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.EntityRelativeMoveStep;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class EntityRelativeMoveLookWirePacket {
	private EntityRelativeMoveLookWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class, Protocol47.class,
			Protocol107.class,
			Protocol777.class,
			Protocol778.class
		));
	}

	static abstract class Base extends AbstractMutable implements MutableEntityRelativeMoveLookPacket, Rotated, EntityPositionPath.Grounded {
		protected int entityId = 0;
		protected boolean onGround, stepped;
		protected byte yaw, pitch;

		protected List<EntityRelativeMoveStep> steps =
			new ArrayList<>(Collections.singletonList(new Step(new RawVector3d(0, 0, 0), 0)));

		@Override
		public boolean onGround() {
			return onGround;
		}

		protected Base() {
			this(
				0,
				false,
				false,
				new ArrayList<>(Collections.singletonList(new Step(new RawVector3d(0, 0, 0), 0))),
				(byte) 0,
				(byte) 0);
		}

		protected Base(
			int entityId,
			boolean onGround,
			boolean stepped,
			List<EntityRelativeMoveStep> steps,
			byte yaw,
			byte pitch) {
			this.entityId = entityId;
			this.onGround = onGround;
			this.stepped = stepped;
			this.steps = steps;
			this.yaw = yaw;
			this.pitch = pitch;
		}

		@Override
		public int entityId() {
			return this.entityId;
		}

		@Override
		public void setEntityId(int value) {
			markMutated();
			this.entityId = value;
		}

		@Override
		public List<EntityRelativeMoveStep> steps() {
			markMutated();
			return Collections.unmodifiableList(steps);
		}

		@Override
		public int stepCount() {
			return steps.size();
		}

		@Override
		public RawVector3d delta(int index) {
			return steps.get(index).delta();
		}

		@Override
		public Rotation rotation() {
			return EntityPositionPath.unpackRotation(yaw, pitch);
		}

		@Override
		public abstract void setSteps(List<? extends EntityRelativeMoveStep> value);
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			StreamCodec.of(
				(output, packet) -> {
					output.writeInt(packet.entityId);
					EntityRelativeMoveStep step = packet.steps.get(0);
					RawVector3d.BYTE_DELTA_STREAM_CODEC.encode(output, step.delta());
					output.writeByte(packet.yaw);
					output.writeByte(packet.pitch);
				},
				input -> {
					int entityId = input.readInt();
					RawVector3d delta = RawVector3d.BYTE_DELTA_STREAM_CODEC.decode(input);
					List<EntityRelativeMoveStep> steps = new ArrayList<>();
					steps.add(new Step(delta, 0));
					byte yaw = input.readByte();
					byte pitch = input.readByte();
					boolean onGround = false;
					return new Protocol5(
						entityId, steps, yaw, pitch, onGround);
				});

		public Protocol5() {
			super();
		}

		public Protocol5(
			int entityId,
			List<EntityRelativeMoveStep> steps,
			byte yaw,
			byte pitch,
			boolean onGround) {
			super(entityId, onGround, false, steps, yaw, pitch);
		}

		@Override
		public void setSteps(List<? extends EntityRelativeMoveStep> value) {
			markMutated();
			if (value.size() != 1 || value.get(0).delayTicks() != 0) {
				throw new IllegalArgumentException("Linear movement requires one step without a delay");
			}
			steps = new ArrayList<>(value);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.of(
				(output, packet) -> {
					ByteBufStreamCodecs.VARINT.encode(output, packet.entityId);
					EntityRelativeMoveStep step = packet.steps.get(0);
					RawVector3d.BYTE_DELTA_STREAM_CODEC.encode(output, step.delta());
					output.writeByte(packet.yaw);
					output.writeByte(packet.pitch);
					output.writeBoolean(packet.onGround);
				},
				input -> {
					int entityId = ByteBufStreamCodecs.VARINT.decode(input);
					RawVector3d delta = RawVector3d.BYTE_DELTA_STREAM_CODEC.decode(input);
					List<EntityRelativeMoveStep> steps = new ArrayList<>();
					steps.add(new Step(delta, 0));
					byte yaw = input.readByte();
					byte pitch = input.readByte();
					boolean onGround = input.readBoolean();
					return new Protocol47(
						entityId, steps, yaw, pitch, onGround);
				});

		public Protocol47() {
			super();
		}

		public Protocol47(
			int entityId,
			List<EntityRelativeMoveStep> steps,
			byte yaw,
			byte pitch,
			boolean onGround) {
			super(entityId, onGround, false, steps, yaw, pitch);
		}

		@Override
		public void setSteps(List<? extends EntityRelativeMoveStep> value) {
			markMutated();
			if (value.size() != 1 || value.get(0).delayTicks() != 0) {
				throw new IllegalArgumentException("Linear movement requires one step without a delay");
			}
			steps = new ArrayList<>(value);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47 && protocolVersion < 107;
		}
	}

	static final class Protocol107 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol107>
			STREAM_CODEC =
			StreamCodec.of(
				(output, packet) -> {
					ByteBufStreamCodecs.VARINT.encode(output, packet.entityId);
					EntityRelativeMoveStep step = packet.steps.get(0);
					RawVector3d.SHORT_DELTA_STREAM_CODEC.encode(output, step.delta());
					output.writeByte(packet.yaw);
					output.writeByte(packet.pitch);
					output.writeBoolean(packet.onGround);
				},
				input -> {
					int entityId = ByteBufStreamCodecs.VARINT.decode(input);
					RawVector3d delta = RawVector3d.SHORT_DELTA_STREAM_CODEC.decode(input);
					List<EntityRelativeMoveStep> steps = new ArrayList<>();
					steps.add(new Step(delta, 0));
					byte yaw = input.readByte();
					byte pitch = input.readByte();
					boolean onGround = input.readBoolean();
					return new Protocol107(
						entityId, steps, yaw, pitch, onGround
					);
				});

		public Protocol107() {
			super();
		}

		public Protocol107(
			int entityId,
			List<EntityRelativeMoveStep> steps,
			byte yaw,
			byte pitch,
			boolean onGround) {
			super(entityId, onGround, false, steps, yaw, pitch);
		}

		@Override
		public void setSteps(List<? extends EntityRelativeMoveStep> value) {
			markMutated();
			if (value.size() != 1 || value.get(0).delayTicks() != 0) {
				throw new IllegalArgumentException("Linear movement requires one step without a delay");
			}
			steps = new ArrayList<>(value);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 107 && protocolVersion < 777;
		}
	}

	private static void encodeTimed(
		ByteBuf output, Base packet, boolean withStartImmediately, boolean startImmediately) {
		ByteBufStreamCodecs.VARINT.encode(output, packet.entityId);
		ByteBufStreamCodecs.VARINT.encode(output, (packet.onGround ? 1 : 0)
			| (packet.stepped ? packet.steps.size() << 1 : 0));
		if (!packet.stepped && packet.steps.size() != 1)
			throw new IllegalArgumentException("Linear movement requires one step");
		if (withStartImmediately && packet.stepped)
			ByteBufStreamCodecs.BOOLEAN.encode(output, startImmediately);
		for (EntityRelativeMoveStep step : packet.steps) {
			if (packet.stepped) ByteBufStreamCodecs.VARINT.encode(output, step.delayTicks());
			RawVector3d.SHORT_DELTA_STREAM_CODEC.encode(output, step.delta());
		}
		output.writeByte(packet.yaw);
		output.writeByte(packet.pitch);
	}

	private interface TimedFactory<T> {
		T create(int entityId, boolean onGround, boolean stepped, boolean startImmediately,
			List<EntityRelativeMoveStep> steps, byte yaw, byte pitch);
	}

	private static <T> T decodeTimed(ByteBuf input, boolean withStartImmediately, TimedFactory<T> factory) {
		int entityId = ByteBufStreamCodecs.VARINT.decode(input);
		int properties = ByteBufStreamCodecs.VARINT.decode(input);
		boolean onGround = (properties & 1) != 0;
		int stepCount = properties >>> 1;
		boolean stepped = stepCount != 0;
		boolean startImmediately = withStartImmediately && stepped && ByteBufStreamCodecs.BOOLEAN.decode(input);
		int count = stepped ? stepCount : 1;

		if (count > input.readableBytes() / (stepped ? 7 : 6))
			throw new IllegalArgumentException("Too many movement steps");
		List<EntityRelativeMoveStep> steps = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			final int ticks = stepped ? ByteBufStreamCodecs.VARINT.decode(input) : 0;
			final RawVector3d delta = RawVector3d.SHORT_DELTA_STREAM_CODEC.decode(input);
			steps.add(new Step(delta, ticks));
		}
		byte yaw = input.readByte();
		byte pitch = input.readByte();
		return factory.create(entityId, onGround, stepped, startImmediately, steps, yaw, pitch);
	}

	static abstract class TimedBase extends Base implements EntityPositionPath.TimedDeltas {
		protected TimedBase() {
			super();
		}

		protected TimedBase(
			int entityId, boolean onGround, boolean stepped, List<EntityRelativeMoveStep> steps,
			byte yaw, byte pitch) {
			super(entityId, onGround, stepped, steps, yaw, pitch);
		}

		@Override public boolean stepped() { return stepped; }
		@Override public int tickOffset(int index) { return steps.get(index).delayTicks(); }

		@Override
		public void setSteps(List<? extends EntityRelativeMoveStep> value) {
			markMutated();
			boolean requiresSteps = value.size() != 1 || value.get(0).delayTicks() != 0;

			if (value.isEmpty()) throw new IllegalArgumentException("Empty movement");
			steps = new ArrayList<>(value);
			stepped = requiresSteps;
		}
	}

	static final class Protocol777 extends TimedBase {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC =
			StreamCodec.of(
				(output, packet) -> encodeTimed(output, packet, false, false),
				input -> decodeTimed(input, false,
					(entityId, onGround, stepped, startImmediately, steps, yaw, pitch) ->
						new Protocol777(entityId, onGround, stepped, steps, yaw, pitch)));

		public Protocol777() {
			super();
		}

		public Protocol777(
			int entityId,
			boolean onGround,
			boolean stepped,
			List<EntityRelativeMoveStep> steps,
			byte yaw,
			byte pitch) {
			super(entityId, onGround, stepped, steps, yaw, pitch);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 777;
		}
	}

	static final class Protocol778 extends TimedBase {
		private boolean startImmediately;

		public static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC =
			StreamCodec.of(
				(output, packet) -> encodeTimed(output, packet, true, packet.startImmediately),
				input -> decodeTimed(input, true, Protocol778::new));

		public Protocol778() {
			super();
		}

		public Protocol778(
			int entityId,
			boolean onGround,
			boolean stepped,
			boolean startImmediately,
			List<EntityRelativeMoveStep> steps,
			byte yaw,
			byte pitch) {
			super(entityId, onGround, stepped, steps, yaw, pitch);
			this.startImmediately = startImmediately;
		}

		@Override
		public boolean startImmediately() {
			return stepped && startImmediately;
		}

		public void setStartImmediately(boolean value) {
			markMutated();
			this.startImmediately = value;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 778;
		}
	}

	public static final class Step implements EntityRelativeMoveStep {
		private final RawVector3d delta;
		private final int ticks;

		public Step(RawVector3d delta, int ticks) {
			this.delta = delta;
			this.ticks = ticks;
		}

		@Override
		public RawVector3d delta() {
			return delta;
		}

		@Override
		public int delayTicks() {
			return ticks;
		}
	}
}
