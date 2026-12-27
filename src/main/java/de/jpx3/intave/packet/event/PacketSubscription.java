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

package de.jpx3.intave.packet.event;

import de.jpx3.intave.packet.CancellationPolicy;
import de.jpx3.intave.packet.ListenerPriority;
import de.jpx3.intave.packet.ListenerStage;
import de.jpx3.intave.share.Cancellable;
import org.jspecify.annotations.NonNull;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class PacketSubscription implements Comparable<PacketSubscription> {
	private final ListenerStage stage;
	private final ListenerPriority priority;
	private final CancellationPolicy cancellationPolicy;
	private final Consumer<PacketEvent> listener;

	private PacketSubscription(
		ListenerStage stage, ListenerPriority priority, CancellationPolicy cancellationPolicy, Consumer<PacketEvent> listener
	) {
		this.stage = stage == ListenerStage.AUTOMATIC ? ListenerStage.AFTER : stage;
		this.priority = priority;
		this.cancellationPolicy = cancellationPolicy;
		this.listener = listener;
	}

	public static PacketSubscription of(Consumer<PacketEvent> listener) {
		return of(ListenerStage.AFTER, ListenerPriority.NORMAL, CancellationPolicy.AUTOMATIC, listener);
	}

	public static PacketSubscription of(
		ListenerStage stage, ListenerPriority priority, CancellationPolicy policy, Consumer<PacketEvent> listener
	) {
		return new PacketSubscription(stage, priority, policy, listener);
	}

	/** Runs in MUTABLE and supplies a cancellation handle for the duration of the callback. */
	public static PacketSubscription mutable(BiConsumer<PacketEvent, Cancellable> listener) {
		return mutable(ListenerPriority.NORMAL, CancellationPolicy.AUTOMATIC, listener);
	}

	public static PacketSubscription mutable(
		ListenerPriority priority, CancellationPolicy policy, BiConsumer<PacketEvent, Cancellable> listener
	) {
		return new PacketSubscription(ListenerStage.MUTABLE, priority, policy,
			event -> event.invokeWithCancellation(listener));
	}

	void dispatch(PacketEvent event) {
		if (!event.isCancelled() || stage.receivesCancelled(cancellationPolicy)) {
			listener.accept(event);
		}
	}

	public CancellationPolicy cancellationPolicy() {
		return cancellationPolicy;
	}

	public ListenerStage stage() {
		return stage;
	}

	public ListenerPriority priority() {
		return priority;
	}

	public boolean allowForPacketMutations() {
		return stage.allowMutations();
	}

	@Override
	public int compareTo(@NonNull PacketSubscription o) {
		int slotComparison = stage.compareTo(o.stage);
		if (slotComparison != 0) {
			return slotComparison;
		}
		int priorityComparison = priority.compareTo(o.priority);
		if (priorityComparison != 0) {
			return priorityComparison;
		}
		return Integer.compare(hashCode(), o.hashCode());
	}
}
