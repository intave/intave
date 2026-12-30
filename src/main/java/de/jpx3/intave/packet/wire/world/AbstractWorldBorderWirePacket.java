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

package de.jpx3.intave.packet.wire.world;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.contract.mutable.MutableWorldBorderUpdate;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.world.border.WorldBorder;

import java.util.Objects;
import java.util.function.UnaryOperator;

abstract class AbstractWorldBorderWirePacket extends AbstractMutable implements MutableWorldBorderUpdate {
	protected WorldBorderAction action;
	protected Position center;
	protected double oldSize, newSize;
	protected long lerpTime;
	protected int absoluteMaxSize, warningDistance, warningDelay;

	protected AbstractWorldBorderWirePacket() {
		this(WorldBorderAction.INITIALIZE, new Position(), 60000000, 60000000, 0, 29999984, 5, 15);
	}

	protected AbstractWorldBorderWirePacket(
		WorldBorderAction action,
		Position center,
		double oldSize,
		double newSize,
		long lerpTime,
		int absoluteMaxSize,
		int warningDistance,
		int warningDelay) {
		this.action = action;
		this.center = center;
		this.oldSize = oldSize;
		this.newSize = newSize;
		this.lerpTime = lerpTime;
		this.absoluteMaxSize = absoluteMaxSize;
		this.warningDistance = warningDistance;
		this.warningDelay = warningDelay;
	}

	public WorldBorderAction action() {
		return action;
	}

	@Override
	public @Nullable UnaryOperator<WorldBorder> snapshotBorderUpdate() {
		double startSize = oldSize;
		double targetSize = newSize;
		long duration = lerpTime;
		switch (action) {
			case SET_SIZE:
				return border -> border.withSize(targetSize);
			case SET_CENTER:
				Position target = center.immutable();
				return border -> border.withCenterAt(target);
			case LERP_SIZE:
				return border -> border.withLerpingSize(startSize, targetSize, duration);
			case INITIALIZE:
				Position origin = center.immutable();
				int limit = absoluteMaxSize;
				return border -> border.withCenterAt(origin)
					.withLerpingSize(startSize, targetSize, duration)
					.withAbsoluteMaxSize(limit);
			default:
				return null;
		}
	}

	public void setAction(WorldBorderAction action) {
		markMutated();
		Objects.requireNonNull(action, "action");
		this.action = action;
	}

	@Override
	public Position center() {
		if (action != WorldBorderAction.SET_CENTER && action != WorldBorderAction.INITIALIZE) {
			return null;
		}
		if (center != null && !center.isImmutable()) {
			markMutated();
		}
		return center;
	}

	@Override
	public Double size() {
		return action == WorldBorderAction.SET_SIZE || action == WorldBorderAction.INITIALIZE ? newSize : null;
	}

	@Override
	public Double oldSize() {
		return action == WorldBorderAction.LERP_SIZE || action == WorldBorderAction.INITIALIZE ? oldSize : null;
	}

	@Override
	public Double newSize() {
		return action == WorldBorderAction.LERP_SIZE || action == WorldBorderAction.INITIALIZE ? newSize : null;
	}

	@Override
	public Long lerpTime() {
		return action == WorldBorderAction.LERP_SIZE || action == WorldBorderAction.INITIALIZE ? lerpTime : null;
	}

	@Override
	public Integer absoluteMaxSize() {
		return action == WorldBorderAction.INITIALIZE ? absoluteMaxSize : null;
	}

	@Override
	public void setCenter(Position value) {
		markMutated();
		if (action != WorldBorderAction.INITIALIZE) {
			setAction(WorldBorderAction.SET_CENTER);
		}
		center = Objects.requireNonNull(value, "center");
	}

	@Override
	public void setSize(double value) {
		markMutated();
		if (action != WorldBorderAction.INITIALIZE) {
			setAction(WorldBorderAction.SET_SIZE);
		}
		newSize = value;
	}

	@Override
	public void setLerp(double oldSize, double newSize, long milliseconds) {
		markMutated();
		if (action != WorldBorderAction.INITIALIZE) {
			setAction(WorldBorderAction.LERP_SIZE);
		}
		this.oldSize = oldSize;
		this.newSize = newSize;
		lerpTime = milliseconds;
	}

	@Override
	public void setAbsoluteMaxSize(int value) {
		markMutated();
		setAction(WorldBorderAction.INITIALIZE);
		absoluteMaxSize = value;
	}

	public double rawOldSize() {
		return oldSize;
	}

	public double rawNewSize() {
		return newSize;
	}

	public long rawLerpTime() {
		return lerpTime;
	}

	public int warningDelay() {
		return warningDelay;
	}

	public int warningDistance() {
		return warningDistance;
	}

}
