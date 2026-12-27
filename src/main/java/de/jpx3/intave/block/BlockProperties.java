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

import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.RawVector3d;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class BlockProperties {
	public static final BlockProperties DEFAULT = builder().build();
	static final BlockProperties NO_COLLISION = builder().noCollision().build();
	static final BlockProperties OFFSET_PLANT = builder().noCollision().offsetType(OffsetType.XZ).build();
	static final BlockProperties OFFSET_GRASS = builder().noCollision().offsetType(OffsetType.XYZ).build();
	static final BlockProperties OFFSET_SPIKE = builder()
		.hardness(1.5F)
		.doesNotSuffocate()
		.offsetType(OffsetType.XZ)
		.maxHorizontalOffset(0.125F)
		.build();

	public enum OffsetType {
		NONE(0), XZ(256), XYZ(4096);

		private final int count;

		OffsetType(int count) {
			this.count = count;
		}

		public int count() {
			return count;
		}

		private int indexAt(int blockX, int blockZ) {
			// Each axis uses four bits. Ignore height so stacked blocks stay aligned.
			int seed = (int) ClientMath.coordinateRandom(blockX, 0, blockZ);
			int x = seed & 15;
			int z = (seed >> 8) & 15;
			int y = this == XYZ ? (seed >> 4) & 15 : 0;
			return (y * 16 + z) * 16 + x;
		}
	}

	private final float hardness;
	private final boolean requiresCorrectTool;
	private final float friction;
	private final float speedFactor;
	private final float jumpFactor;
	private final float bounceRestitution;
	private final boolean climbable;
	private final boolean climbableSneakLimit;
	private final boolean soulSpeedAffected;
	private final boolean suffocates;
	private final boolean hasCollision;
	private final OffsetType offsetType;
	private final float maxHorizontalOffset;
	private final AtomicReferenceArray<RawVector3d> offsets;

	private BlockProperties(Builder builder) {
		hardness = builder.hardness;
		requiresCorrectTool = builder.requiresCorrectTool;
		friction = builder.friction;
		speedFactor = builder.speedFactor;
		jumpFactor = builder.jumpFactor;
		bounceRestitution = builder.bounceRestitution;
		climbable = builder.climbable;
		climbableSneakLimit = builder.climbableSneakLimit;
		soulSpeedAffected = builder.soulSpeedAffected;
		suffocates = builder.suffocates;
		hasCollision = builder.hasCollision;
		offsetType = builder.offsetType;
		maxHorizontalOffset = builder.maxHorizontalOffset;
		offsets = offsetType == OffsetType.NONE ? null : new AtomicReferenceArray<>(offsetType.count());
	}

	public float hardness() {
		return hardness;
	}

	public boolean requiresCorrectTool() {
		return requiresCorrectTool;
	}

	public float friction() {
		return friction;
	}

	public float speedFactor() {
		return speedFactor;
	}

	public float jumpFactor() {
		return jumpFactor;
	}

	public float bounceRestitution() {
		return bounceRestitution;
	}

	public boolean climbable() {
		return climbable;
	}

	public boolean climbableSneakLimit() {
		return climbableSneakLimit;
	}

	public boolean soulSpeedAffected() {
		return soulSpeedAffected;
	}

	/** Default state only. For example, extending a piston can change whether it suffocates. */
	public boolean suffocates() {
		return suffocates;
	}

	/** Controls the default collision shape. Blocks such as scaffolding supply their own shape. */
	public boolean hasCollision() {
		return hasCollision;
	}

	public OffsetType offsetType() {
		return offsetType;
	}

	public float maxHorizontalOffset() {
		return maxHorizontalOffset;
	}

	RawVector3d offsetAt(BlockPosition position) {
		return offsetAt(position.getX(), position.getZ());
	}

	public RawVector3d offsetAt(int blockX, int blockZ) {
		if (offsets == null) {
			return RawVector3d.ZERO;
		}
		int index = offsetType.indexAt(blockX, blockZ);
		RawVector3d offset = offsets.get(index);
		if (offset != null) {
			return offset;
		}
		double x = horizontalOffset(index & 15);
		double z = horizontalOffset((index >> 4) & 15);
		double y = offsetType == OffsetType.XYZ ? ((index >> 8) / 15.0F - 1.0D) * 0.2F : 0.0D;
		offset = new RawVector3d(x, y, z);
		if (offsets.compareAndSet(index, null, offset)) {
			return offset;
		}
		return offsets.get(index);
	}

	private double horizontalOffset(int key) {
		double offset = key / 15.0F * 0.5D - 0.25D;
		return Math.max(-maxHorizontalOffset, Math.min(maxHorizontalOffset, offset));
	}

	public static Builder builder() {
		return new Builder();
	}

	public static final class Builder {
		private float hardness;
		private boolean requiresCorrectTool;
		private float friction = 0.6F;
		private float speedFactor = 1.0F;
		private float jumpFactor = 1.0F;
		private float bounceRestitution;
		private boolean climbable;
		private boolean climbableSneakLimit = true;
		private boolean soulSpeedAffected;
		private boolean suffocates = true;
		private boolean hasCollision = true;
		private OffsetType offsetType = OffsetType.NONE;
		private float maxHorizontalOffset = 0.25F;

		private Builder() {
		}

		public Builder hardness(float hardness) {
			this.hardness = hardness;
			return this;
		}

		public Builder requiresCorrectTool() {
			requiresCorrectTool = true;
			return this;
		}

		public Builder friction(float friction) {
			this.friction = friction;
			return this;
		}

		public Builder speedFactor(float speedFactor) {
			this.speedFactor = speedFactor;
			return this;
		}

		public Builder jumpFactor(float jumpFactor) {
			this.jumpFactor = jumpFactor;
			return this;
		}

		public Builder bounceRestitution(float bounceRestitution) {
			this.bounceRestitution = bounceRestitution;
			return this;
		}

		public Builder climbable() {
			climbable = true;
			return this;
		}

		public Builder withoutClimbableSneakLimit() {
			climbableSneakLimit = false;
			return this;
		}

		public Builder soulSpeedAffected() {
			soulSpeedAffected = true;
			return this;
		}

		public Builder doesNotSuffocate() {
			suffocates = false;
			return this;
		}

		public Builder noCollision() {
			hasCollision = false;
			return doesNotSuffocate();
		}

		public Builder offsetType(OffsetType offsetType) {
			this.offsetType = Objects.requireNonNull(offsetType, "offsetType");
			return this;
		}

		public Builder maxHorizontalOffset(float maxHorizontalOffset) {
			if (!Float.isFinite(maxHorizontalOffset) || maxHorizontalOffset < 0.0F) {
				throw new IllegalArgumentException("Invalid maximum horizontal offset " + maxHorizontalOffset);
			}
			this.maxHorizontalOffset = maxHorizontalOffset;
			return this;
		}

		public BlockProperties build() {
			return new BlockProperties(this);
		}
	}
}
