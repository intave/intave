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

package de.jpx3.intave.module.linker.packetperfect;

import de.jpx3.intave.packet.CancellationPolicy;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.ListenerPriority;
import de.jpx3.intave.packet.ListenerStage;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Retention(RetentionPolicy.RUNTIME)
public @interface OnReceive {
	/** Limits delivery to the listed states. An empty list accepts every state. */
	ConnectionState[] state() default {};
	ListenerPriority priority() default ListenerPriority.NORMAL;
	ListenerStage stage() default ListenerStage.AUTOMATIC;
	CancellationPolicy cancellationPolicy() default CancellationPolicy.AUTOMATIC;
}
