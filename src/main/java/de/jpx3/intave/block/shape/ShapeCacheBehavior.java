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

public enum ShapeCacheBehavior {
	/** Both collision overloads agree for a given state, protocol and position. */
	STATE,
	/** A packet changing a neighboring block can change the shape. */
	NEIGHBORS,
	/** Movement, equipment or animation can change the shape without a block update. */
	DYNAMIC
}
