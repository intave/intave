/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.block.shape;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.BlockProperties;
import de.jpx3.intave.block.OffsetType;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.doubles.DoubleOpenHashSet;
import it.unimi.dsi.fastutil.doubles.DoubleSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ShiftedBlockShape implements BlockShape {
	// Keep the low bit compatible with the original world-space boolean.
	private static final int WORLD_SPACE = 1;
	private static final int POSITION_DEPENDENT = 2;
	private static final int CUSTOM_VERTICAL_OFFSET = 4;
	public static final StreamCodec<ByteBuf, ByteBuf, ShiftedBlockShape> STREAM_CODEC = StreamCodec.of(
		(output, shape) -> {
			BlockShape.STREAM_CODEC.encode(output, shape.base);
			output.writeDouble(shape.offsetX);
			output.writeDouble(shape.offsetY);
			output.writeDouble(shape.offsetZ);
			int flags = shape.worldSpace ? WORLD_SPACE : 0;
			if (shape.properties == null) {
				output.writeByte(flags);
				return;
			}
			double vertical = shape.properties.maxVerticalOffset();
			if (vertical != BlockProperties.DEFAULT.maxVerticalOffset()) {
				flags |= CUSTOM_VERTICAL_OFFSET;
			}
			output.writeByte(flags | POSITION_DEPENDENT);
			OffsetType.STREAM_CODEC.encode(output, shape.properties.offsetType());
			output.writeFloat(shape.properties.maxHorizontalOffset());
			if ((flags & CUSTOM_VERTICAL_OFFSET) != 0) {
				output.writeDouble(vertical);
			}
		},
		input -> {
			BlockShape base = BlockShape.STREAM_CODEC.decode(input);
			double x = input.readDouble(), y = input.readDouble(), z = input.readDouble();
			int flags = input.readUnsignedByte();
			BlockProperties properties = null;
			if ((flags & POSITION_DEPENDENT) != 0) {
				BlockProperties.Builder builder = BlockProperties.builder()
					.offsetType(OffsetType.STREAM_CODEC.decode(input))
					.maxHorizontalOffset(input.readFloat());
				if ((flags & CUSTOM_VERTICAL_OFFSET) != 0) {
					builder.maxVerticalOffset(input.readDouble());
				}
				properties = builder.build();
			}
			return new ShiftedBlockShape(base, x, y, z, (flags & WORLD_SPACE) != 0, properties);
		}
	);

	private final BlockShape base;
	private final double offsetX, offsetY, offsetZ;
	private final boolean worldSpace;
	private final @Nullable BlockProperties properties;
	private volatile List<BoundingBox> boxes;

	public ShiftedBlockShape(BlockShape base, BlockProperties properties) {
		this(base, 0, 0, 0, false, properties);
	}

	public ShiftedBlockShape(BlockShape base, double offsetX, double offsetY, double offsetZ) {
		this(base, offsetX, offsetY, offsetZ, false, null);
	}

	private ShiftedBlockShape(
		BlockShape base, double offsetX, double offsetY, double offsetZ, boolean worldSpace, @Nullable BlockProperties properties
	) {
		this.base = base;
		this.offsetX = offsetX;
		this.offsetY = offsetY;
		this.offsetZ = offsetZ;
		this.worldSpace = worldSpace;
		this.properties = properties;
	}

	@Override
	public BlockShape toWorldSpace(int posX, int posY, int posZ) {
		if (worldSpace || isEmpty()) {
			return this;
		}
		if (properties != null) {
			RawVector3d offset = properties.offsetAt(posX, posZ);
			return new ShiftedBlockShape(base, posX + offset.x(), posY + offset.y(), posZ + offset.z(), true, properties);
		}
		return new ShiftedBlockShape(base, posX + offsetX, posY + offsetY, posZ + offsetZ, true, null);
	}

	@Override
	public BlockShape toLocalSpace(int posX, int posY, int posZ) {
		if (!worldSpace) {
			return this;
		}
		if (properties != null) {
			return new ShiftedBlockShape(base, properties);
		}
		return new ShiftedBlockShape(base, offsetX - posX, offsetY - posY, offsetZ - posZ);
	}

	@Override
	public double allowedOffset(Axis axis, BoundingBox entity, double offset) {
		return base.allowedOffset(axis, entity.offset(-offsetX, -offsetY, -offsetZ), offset);
	}

	@Override
	public double min(Axis axis) {
		return base.min(axis) + axis.select(offsetX, offsetY, offsetZ);
	}

	@Override
	public double max(Axis axis) {
		return base.max(axis) + axis.select(offsetX, offsetY, offsetZ);
	}

	@Override
	public boolean intersectsWith(BoundingBox boundingBox) {
		return base.intersectsWith(boundingBox.offset(-offsetX, -offsetY, -offsetZ));
	}

	@Override
	public boolean strictlyInside(double x, double y, double z) {
		return base.strictlyInside(x - offsetX, y - offsetY, z - offsetZ);
	}

	@Override
	public void appendUnsortedCoordsTo(Axis axis, DoubleSet appendTo) {
		double offset = axis.select(offsetX, offsetY, offsetZ);
		if (offset == 0) {
			base.appendUnsortedCoordsTo(axis, appendTo);
			return;
		}
		if (base instanceof BoundingBox || base.isCubic()) {
			appendTo.add(min(axis));
			appendTo.add(max(axis));
			return;
		}
		DoubleSet coordinates = new DoubleOpenHashSet();
		base.appendUnsortedCoordsTo(axis, coordinates);
		coordinates.forEach((double coordinate) -> appendTo.add(coordinate + offset));
	}

	@Override
	public boolean clip(BlockClip ray) {
		return ray.clipShifted(base, offsetX, offsetY, offsetZ);
	}

	@Override
	@Nullable
	public BlockRaytrace raytrace(Position origin, Position target) {
		return base.raytrace(origin.add(-offsetX, -offsetY, -offsetZ), target.add(-offsetX, -offsetY, -offsetZ));
	}

	private BoundingBox translate(BoundingBox box) {
		return worldSpace ? box.offset(offsetX, offsetY, offsetZ) : box.originOffset(offsetX, offsetY, offsetZ);
	}

	@Override
	public BoundingBox outline() {
		return translate(base.outline());
	}

	@Override
	public List<BoundingBox> elementaryBoxes() {
		List<BoundingBox> result = boxes;
		if (result == null) {
			List<BoundingBox> source = base.elementaryBoxes();
			List<BoundingBox> translated = new ArrayList<>(source.size());
			for (BoundingBox box : source) {
				translated.add(translate(box));
			}
			result = Collections.unmodifiableList(translated);
			boxes = result;
		}
		return result;
	}

	@Override
	public boolean isEmpty() {
		return base.isEmpty();
	}

	@Override
	public boolean isCubic() {
		return offsetX == 0 && offsetY == 0 && offsetZ == 0 && base.isCubic();
	}
}
