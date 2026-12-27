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

package de.jpx3.intave.block.shape;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.Position;

import java.util.ArrayDeque;

public final class BlockClip {
	private static final double EPSILON = 1.0E-7;
	private static final ThreadLocal<ArrayDeque<BlockClip>> AVAILABLE = ThreadLocal.withInitial(ArrayDeque::new);
	private double x, y, z;
	private double dx, dy, dz;
	private double fraction;
	private Direction face;

	public BlockClip(Position from, Position to) {
		reset(from, to);
	}

	private void reset(Position from, Position to) {
		x = from.getX();
		y = from.getY();
		z = from.getZ();
		dx = to.getX() - x;
		dy = to.getY() - y;
		dz = to.getZ() - z;
		fraction = 1.0;
		face = null;
	}

	private static BlockClip acquire(ArrayDeque<BlockClip> available, Position from, Position to) {
		BlockClip ray = available.pollFirst();
		if (ray == null) {
			return new BlockClip(from, to);
		}
		ray.reset(from, to);
		return ray;
	}

	double probeX() {
		return x + dx * 0.001;
	}

	double probeY() {
		return y + dy * 0.001;
	}

	double probeZ() {
		return z + dz * 0.001;
	}

	boolean clipShifted(BlockShape shape, double offsetX, double offsetY, double offsetZ) {
		double startX = x, startY = y, startZ = z;
		try {
			x -= offsetX;
			y -= offsetY;
			z -= offsetZ;
			return shape.clip(this);
		} finally {
			// Keep the hit fraction and face, but report the hit in the caller's coordinates.
			x = startX;
			y = startY;
			z = startZ;
		}
	}

	@Nullable
	static MovingObjectPosition clipShape(
		BlockShape shape, Position from, Position to,
		BlockPosition block, boolean oppositeInsideFace
	) {
		if (shape.isEmpty() || from.distanceSquared(to) < EPSILON) {
			return null;
		}
		ArrayDeque<BlockClip> available = AVAILABLE.get();
		BlockClip ray = acquire(available, from, to);
		try {
			return ray.result(block, shape.clip(ray), oppositeInsideFace);
		} finally {
			available.addFirst(ray);
		}
	}

	@Nullable
	public static MovingObjectPosition clipBox(
		Position from, Position to, BlockPosition block, boolean oppositeInsideFace,
		double minX, double minY, double minZ, double maxX, double maxY, double maxZ
	) {
		double x = from.getX(), y = from.getY(), z = from.getZ();
		double dx = to.getX() - x, dy = to.getY() - y, dz = to.getZ() - z;
		if (dx * dx + dy * dy + dz * dz < EPSILON) {
			return null;
		}
		double px = x + dx * 0.001, py = y + dy * 0.001, pz = z + dz * 0.001;
		if (px >= minX && px < maxX && py >= minY && py < maxY && pz >= minZ && pz < maxZ) {
			return insideHit(px, py, pz, dx, dy, dz, block, oppositeInsideFace);
		}
		Direction side = entryFace(x, y, z, dx, dy, dz, minX, minY, minZ, maxX, maxY, maxZ, 1.0);
		if (side == null) {
			return null;
		}
		double t = fractionAt(side, x, y, z, dx, dy, dz, minX, minY, minZ, maxX, maxY, maxZ);
		return new MovingObjectPosition(x + dx * t, y + dy * t, z + dz * t, side, block);
	}

	@Nullable
	public static Position clipEntryPosition(Position from, Position to, double minX, double minY, double minZ,
	                                         double maxX, double maxY, double maxZ) {
		double x = from.getX(), y = from.getY(), z = from.getZ();
		double dx = to.getX() - x, dy = to.getY() - y, dz = to.getZ() - z;
		Direction side = entryFace(x, y, z, dx, dy, dz, minX, minY, minZ, maxX, maxY, maxZ, 1.0);
		if (side == null) {
			return null;
		}
		double t = fractionAt(side, x, y, z, dx, dy, dz, minX, minY, minZ, maxX, maxY, maxZ);
		return new Position(x + dx * t, y + dy * t, z + dz * t);
	}

	public boolean clipBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
		if (probeX() >= minX && probeX() < maxX && probeY() >= minY && probeY() < maxY && probeZ() >= minZ && probeZ() < maxZ) {
			return true;
		}
		clipEntry(minX, minY, minZ, maxX, maxY, maxZ);
		return false;
	}

	public void clipEntry(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
		Direction side = entryFace(x, y, z, dx, dy, dz, minX, minY, minZ, maxX, maxY, maxZ, fraction);
		if (side != null) {
			fraction = fractionAt(side, x, y, z, dx, dy, dz, minX, minY, minZ, maxX, maxY, maxZ);
			face = side;
		}
	}

	@Nullable
	private static Direction entryFace(
		double x, double y, double z,
		double dx, double dy, double dz,
		double minX, double minY, double minZ,
		double maxX, double maxY, double maxZ,
		double limit
	) {
		double tx = entryOnAxis(x, dx, minX, maxX, y, z, dy, dz, minY, maxY, minZ, maxZ, limit);
		double ty = entryOnAxis(y, dy, minY, maxY, z, x, dz, dx, minZ, maxZ, minX, maxX, tx);
		double tz = entryOnAxis(z, dz, minZ, maxZ, x, y, dx, dy, minX, maxX, minY, maxY, ty);
		if (tz < ty) {
			return dz > 0 ? Direction.NORTH : Direction.SOUTH;
		}
		if (ty < tx) {
			return dy > 0 ? Direction.DOWN : Direction.UP;
		}
		if (tx < limit) {
			return dx > 0 ? Direction.WEST : Direction.EAST;
		}
		return null;
	}

	private static double entryOnAxis(
		double start, double delta,
		double min, double max,
		double startU, double startV,
		double du, double dv,
		double minU, double maxU,
		double minV, double maxV,
		double limit
	) {
		if (Math.abs(delta) <= EPSILON) {
			return limit;
		}
		double t = ((delta > 0 ? min : max) - start) / delta;
		if (!(t > 0.0 && t < limit)) {
			return limit;
		}
		double u = startU + t * du;
		double v = startV + t * dv;
		return minU - EPSILON < u && u < maxU + EPSILON && minV - EPSILON < v && v < maxV + EPSILON ? t : limit;
	}

	private static double fractionAt(
		Direction side, double x, double y, double z, double dx, double dy, double dz,
		double minX, double minY, double minZ, double maxX, double maxY, double maxZ
	) {
		switch (side) {
			case WEST:
				return (minX - x) / dx;
			case EAST:
				return (maxX - x) / dx;
			case DOWN:
				return (minY - y) / dy;
			case UP:
				return (maxY - y) / dy;
			case NORTH:
				return (minZ - z) / dz;
			case SOUTH:
				return (maxZ - z) / dz;
			default:
				throw new AssertionError(side);
		}
	}

	@Nullable
	public Position entryPosition() {
		return face == null ? null : new Position(x + dx * fraction, y + dy * fraction, z + dz * fraction);
	}

	@Nullable
	private MovingObjectPosition result(
		BlockPosition block, boolean inside, boolean oppositeInsideFace
	) {
		if (inside) {
			return insideHit(probeX(), probeY(), probeZ(), dx, dy, dz, block, oppositeInsideFace);
		}
		if (face == null) {
			return null;
		}
		return new MovingObjectPosition(x + dx * fraction, y + dy * fraction, z + dz * fraction, face, block);
	}

	private static MovingObjectPosition insideHit(
		double x, double y, double z,
		double dx, double dy, double dz,
		BlockPosition block, boolean oppositeInsideFace
	) {
		Direction look = Direction.getFacingFromVector((float) dx, (float) dy, (float) dz);
		return new MovingObjectPosition(x, y, z, oppositeInsideFace ? look.getOpposite() : look, block);
	}
}
