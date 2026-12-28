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
import de.jpx3.intave.packet.contract.immutable.EntityPositionUpdate;
import de.jpx3.intave.packet.contract.immutable.EntityRelativeMovement;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.count;

public final class EntityPositionPath {
	public interface Grounded {
		boolean onGround();
	}

	public interface TimedDeltas extends EntityRelativeMovement {
		boolean stepped();
		int tickOffset(int index);

		default boolean startImmediately() {
			return false;
		}

		default int[] snapshotTickOffsets() {
			if (!stepped()) {
				return null;
			}
			int[] offsets = new int[stepCount()];
			for (int i = 0; i < offsets.length; i++) {
				offsets[i] = tickOffset(i);
			}
			return offsets;
		}
	}

	public interface AbsoluteMovement extends EntityPositionUpdate {
		default boolean hasRelativePosition() {
			return false;
		}

		default EntityPositionPath snapshotPath() {
			return null;
		}

		UnaryOperator<Rotation> snapshotRotationUpdate();
	}

	static Rotation unpackRotation(byte yaw, byte pitch) {
		return new Rotation(yaw * (360f / 256), pitch * (360f / 256));
	}

	public static final StreamCodec<ByteBuf, ByteBuf, EntityPositionPath> STREAM_CODEC = codec(false);
	public static final StreamCodec<ByteBuf, ByteBuf, EntityPositionPath> STREAM_CODEC_778 = codec(true);

	private static StreamCodec<ByteBuf, ByteBuf, EntityPositionPath> codec(boolean withStartImmediately) {
		return StreamCodec.of(
			(output, path) -> {
				ByteBufStreamCodecs.VARINT.encode(output, path.stepped ? 1 : 0);
				if (path.stepped) {
					ByteBufStreamCodecs.VARINT.encode(output, path.steps.size());
					for (Step step : path.steps) {
						Step.STREAM_CODEC.encode(output, step);
					}
					if (withStartImmediately) {
						ByteBufStreamCodecs.BOOLEAN.encode(output, path.startImmediately);
					}
				} else {
					Position.STREAM_CODEC.encode(output, path.endPosition());
				}
			},
			input -> {
				int type = ByteBufStreamCodecs.VARINT.decode(input);
				if (type == 0) {
					return linear(Position.STREAM_CODEC.decode(input));
				}
				if (type != 1) {
					throw new IllegalArgumentException("Invalid position path type: " + type);
				}
				int reserved = withStartImmediately ? 1 : 0;
				int size = count(input, Math.max(0, input.readableBytes() - reserved) / 25);
				List<Step> steps = new ArrayList<>(size);
				for (int i = 0; i < size; i++) {
					steps.add(Step.STREAM_CODEC.decode(input));
				}
				boolean startImmediately = withStartImmediately && ByteBufStreamCodecs.BOOLEAN.decode(input);
				return new EntityPositionPath(true, steps, startImmediately);
			}
		);
	}

	private final boolean stepped;
	private final List<Step> steps;
	private final boolean startImmediately;

	public EntityPositionPath(boolean stepped, List<Step> steps) {
		this(stepped, steps, false);
	}

	public EntityPositionPath(boolean stepped, List<Step> steps, boolean startImmediately) {
		if (steps.isEmpty()) {
			throw new IllegalArgumentException("Empty position path");
		}
		if (!stepped && (steps.size() != 1 || steps.get(0).tickOffset() != 0 || startImmediately)) {
			throw new IllegalArgumentException("Linear position paths require one step with a zero tick offset");
		}
		this.stepped = stepped;
		this.steps = Collections.unmodifiableList(new ArrayList<>(steps));
		this.startImmediately = startImmediately;
	}

	public static EntityPositionPath linear(Position position) {
		return new EntityPositionPath(false, Collections.singletonList(new Step(position, 0)));
	}

	public boolean stepped() {
		return stepped;
	}

	public boolean startImmediately() {
		return startImmediately;
	}

	public List<Step> steps() {
		return steps;
	}

	public Position endPosition() {
		return steps.get(steps.size() - 1).position();
	}

	public EntityPositionPath withEndPosition(Position position) {
		List<Step> updated = new ArrayList<>(steps);
		int last = updated.size() - 1;
		updated.set(last, new Step(position, updated.get(last).tickOffset()));
		return new EntityPositionPath(stepped, updated, startImmediately);
	}

	EntityPositionPath immutable() {
		for (Step step : steps) {
			if (!step.position().isImmutable()) {
				List<Step> snapshot = new ArrayList<>(steps.size());
				for (Step entry : steps) {
					snapshot.add(new Step(entry.position().immutable(), entry.tickOffset()));
				}
				return new EntityPositionPath(stepped, snapshot, startImmediately);
			}
		}
		return this;
	}

	@Override
	public String toString() {
		return "EntityPositionPath{" +
			"stepped=" + stepped +
			", steps=" + steps +
			", startImmediately=" + startImmediately +
			'}';
	}

	public static final class Step {
		public static final StreamCodec<ByteBuf, ByteBuf, Step> STREAM_CODEC = StreamCodec.compound(
			Position.STREAM_CODEC, Step::position,
			ByteBufStreamCodecs.VARINT, Step::tickOffset,
			Step::new
		);

		private final Position position;
		private final int tickOffset;

		public Step(Position position, int tickOffset) {
			this.position = Objects.requireNonNull(position, "position");
			this.tickOffset = tickOffset;
		}

		public Position position() {
			return position;
		}

		public int tickOffset() {
			return tickOffset;
		}

		@Override
		public String toString() {
			return "Step{" +
				"position=" + position +
				", tickOffset=" + tickOffset +
				'}';
		}

		@Override
		public int hashCode() {
			return Objects.hash(position, tickOffset);
		}

		@Override
		public boolean equals(Object obj) {
			if (this == obj) {
				return true;
			}
			if (!(obj instanceof Step)) {
				return false;
			}
			Step other = (Step) obj;
			return position.equals(other.position) && tickOffset == other.tickOffset;
		}
	}
}
