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

package de.jpx3.intave.module.feedback.analysis;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.module.feedback.FeedbackQueue;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.share.HistoryWindow;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class FeedbackStream implements AutoCloseable {
	private final FeedbackQueue queue;
	private final LatencyProfile latency;
	private final List<Registration> registrations = new CopyOnWriteArrayList<>();
	private boolean closed;

	public FeedbackStream(FeedbackQueue queue, BooleanSupplier recentlyAttacked) {
		this.queue = queue;
		latency = new LatencyProfile(recentlyAttacked);
		observe().filter(event -> event.position() != FeedbackPosition.PRE_BUNDLE).subscribe(latency::record);
	}

	public LatencyProfile latency() {
		return latency;
	}

	public int pendingCount() {
		return queue.size();
	}

	public @Nullable FeedbackEvent oldestPending() {
		return queue.oldestEvent();
	}

	public synchronized FeedbackSubscription subscribe(FeedbackSubscriber subscriber) {
		Objects.requireNonNull(subscriber);
		if (closed) {
			return () -> {
			};
		}
		Registration registration = new Registration(registrations, subscriber);
		registrations.add(registration);
		return registration;
	}

	public FeedbackSubscription onReply(Consumer<FeedbackResult> listener) {
		return observe().subscribe(listener);
	}

	public FeedbackSubscription onReply(Server source, Consumer<FeedbackResult> listener) {
		return observe().source(source).subscribe(listener);
	}

	public FeedbackSubscription onWindow(Server source, int previous, int following, Consumer<FeedbackWindow> listener) {
		return observe().source(source).window(previous, following).subscribe(listener);
	}

	public Observation observe() {
		return new Observation(context -> true, false);
	}

	public final class Observation {
		private final Predicate<FeedbackEvent> filter;
		private final boolean includeEmulated;

		private Observation(Predicate<FeedbackEvent> filter, boolean includeEmulated) {
			this.filter = filter;
			this.includeEmulated = includeEmulated;
		}

		public Observation source(Server first, Server... others) {
			EnumSet<Server> sources = EnumSet.of(first, others);
			return filter(context -> sources.contains(context.source()));
		}

		public Observation filter(Predicate<FeedbackEvent> predicate) {
			return new Observation(filter.and(predicate), includeEmulated);
		}

		public Observation includeEmulated() {
			return new Observation(filter, true);
		}

		public FeedbackSubscription subscribe(Consumer<FeedbackResult> listener) {
			Objects.requireNonNull(listener);
			return listen(result -> {
				if (filter.test(result.context())) {
					listener.accept(result);
				}
			});
		}

		public Windows window(int previous, int following) {
			return new Windows(previous, following);
		}

		private FeedbackSubscription listen(Consumer<FeedbackResult> listener) {
			return FeedbackStream.this.subscribe(new FeedbackSubscriber() {
				@Override
				public void resolved(FeedbackResult result) {
					if (result.measured() || includeEmulated && result.status() == FeedbackStatus.EMULATED) {
						listener.accept(result);
					}
				}
			});
		}

		public final class Windows {
			private final int previous, following;

			private Windows(int previous, int following) {
				this.previous = previous;
				this.following = following;
			}

			public FeedbackSubscription subscribe(Consumer<FeedbackWindow> listener) {
				Objects.requireNonNull(listener);
				if (previous < 0 || following < 0) {
					throw new IllegalArgumentException("Negative window size");
				}
				// Even a previous-only window needs the anchor to select the source.
				int depth = Math.max(1, following);
				HistoryWindow<FeedbackResult> history = new HistoryWindow<>(Math.addExact(previous, depth));
				return listen(result -> {
					history.add(result);
					if (history.size() < depth) {
						return;
					}
					FeedbackResult anchor = history.back(depth - 1);
					if (anchor.position() == FeedbackPosition.PRE_BUNDLE || anchor.position() == FeedbackPosition.BEFORE) return;
					if (filter.test(anchor.context())) {
						listener.accept(new FeedbackWindow(anchor, history, following));
					}
				});
			}
		}
	}

	public void queued(FeedbackEvent context) {
		publish(context, FeedbackSubscriber::queued);
	}

	public void resolved(FeedbackEvent event, FeedbackStatus status, long arrival, long tick) {
		publish(new FeedbackResult(event, status, arrival, tick), FeedbackSubscriber::resolved);
	}

	private <T> void publish(T event, BiConsumer<FeedbackSubscriber, T> notify) {
		for (Registration registration : registrations) {
			FeedbackSubscriber listener = registration.listener;
			if (listener == null) {
				continue;
			}
			try {
				notify.accept(listener, event);
			} catch (Exception failure) {
				IntaveLogger.report("Feedback subscriber failed", failure);
			}
		}
	}

	@Override
	public void close() {
		synchronized (this) {
			if (closed) {
				return;
			}
			closed = true;
		}
		try {
			for (FeedbackEvent context : queue.pendingEvents()) {
				resolved(context, FeedbackStatus.ABANDONED, -1, -1);
			}
		} finally {
			for (Registration registration : registrations) {
				registration.close();
			}
		}
	}

	private static final class Registration implements FeedbackSubscription {
		private List<Registration> registrations;
		private volatile FeedbackSubscriber listener;

		private Registration(List<Registration> registrations, FeedbackSubscriber listener) {
			this.registrations = registrations;
			this.listener = listener;
		}

		@Override
		public synchronized void close() {
			if (listener == null) {
				return;
			}
			listener = null;
			registrations.remove(this);
			registrations = null;
		}
	}
}
