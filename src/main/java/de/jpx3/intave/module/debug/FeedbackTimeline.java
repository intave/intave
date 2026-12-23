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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.module.feedback.analysis.*;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.BiConsumer;

import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.module.feedback.analysis.FeedbackPosition.AFTER;
import static de.jpx3.intave.module.feedback.analysis.FeedbackPosition.BEFORE;
import static de.jpx3.intave.module.feedback.analysis.FeedbackPosition.PRE_BUNDLE;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;

/** The viewer's five recent resolutions and the latest knockback, including pending requests. */
final class FeedbackTimeline implements FeedbackSubscriber {
  private static final int HISTORY = 5;
  private final Deque<FeedbackResult> recent = new ArrayDeque<>();
  private final Deque<FeedbackResult> next = new ArrayDeque<>();
  private FeedbackSubscription events, summaries;
  private FeedbackEvent outside, before, after;
  private FeedbackResult prior, outsideReply, beforeReply, afterReply, lastEvictedReply;

  void subscribe(User user) {
    if (events != null) {
	    return;
    }
    FeedbackStream stream = user.meta().connection().feedback();
    events = stream.subscribe(this);
    summaries = stream.observe().source(ENTITY_VELOCITY, ADD_ENTITY_MOTION, EXPLOSION)
      .includeEmulated().window(3, 1).subscribe(window -> summarize(user, window));
  }

  void close() {
    if (events != null) {
	    events.close();
    }
    if (summaries != null) {
	    summaries.close();
    }
    events = summaries = null;
  }

  @Override public void queued(FeedbackEvent context) {
    Server type = context.source();
    if (type != ENTITY_VELOCITY && type != ADD_ENTITY_MOTION && type != EXPLOSION) {
	    return;
    }
    if (context.position() == PRE_BUNDLE) {
      outside = context;
      outsideReply = null;
    } else if (context.position() == BEFORE) {
      if (outside != null && outside.groupId() != context.groupId()) {
        outside = null;
        outsideReply = null;
      }
      before = context;
      after = null;
      prior = recent.peekLast();
      if (prior != null && prior.context().sequence() + 1 != before.groupId()) {
	      prior = null;
      }
      beforeReply = afterReply = null;
      next.clear();
    } else if (context.position() == AFTER && before != null && before.groupId() == context.groupId()) {
      after = context;
    }
  }

  @Override public void resolved(FeedbackResult result) {
    if (result.status() == FeedbackStatus.ABANDONED) {
	    return;
    }
    if (before != null) {
      if (result.context() == outside) {
        prior = recent.peekLast();
        outsideReply = result;
      } else if (result.context() == before) {
        if (outside == null) prior = recent.peekLast();
        beforeReply = result;
      } else if (result.context() == after) {
        afterReply = result;
      } else if (afterReply != null && next.size() < 2) {
        next.addLast(result);
      }
    }
    if (recent.size() == HISTORY) {
      FeedbackResult evicted = recent.removeFirst();
      if (evicted.measured()) {
	      lastEvictedReply = evicted;
      }
    }
    recent.addLast(result);
  }

  private void summarize(User user, FeedbackWindow window) {
    FeedbackWindow.Samples previous = window.previous();
    if (previous.isEmpty()) {
	    return;
    }
    FeedbackResult first = previous.get(previous.size() - 1);
    FeedbackResult last = window.anchor();
    if (first.position() != BEFORE || first.context().groupId() != last.context().groupId()) {
	    return;
    }
    int index = previous.size() - 2;
    FeedbackResult reference = index < 0 ? null : previous.get(index);
    if (reference != null && reference.position() == PRE_BUNDLE && reference.context().groupId() == last.context().groupId()) {
      index--;
    } else {
      reference = null;
    }
    String prior = index < 0 ? "" : "    §7Prior #" + previous.get(index).context().sequence()
      + "  " + outcome(previous.get(index));
    user.sendMessage("§3[Feedback] §f" + title(first.context()) + prior
      + (reference == null ? "" : summaryRow("Outside", reference))
      + summaryRow("Before", first) + summaryRow("After", last)
      + (reference == null ? "" : "\n§fOutside → Before    " + comparison(reference, first))
      + "\n§fBefore → After    " + comparison(first, last));
  }

  private String summaryRow(String name, FeedbackResult result) {
    return "\n§b" + name + " " + label(result.context()) + "  " + outcome(result) + "  §7Key " + result.context().key();
  }

  void display(BiConsumer<String, String> line, long now, FeedbackStream feedback) {
    if (before == null || after == null) {
      line.accept("Waiting for knockback", "gray");
    } else {
      line.accept(title(before), "white");
      line.accept("Queued → Reply in ms from the first request", "gray");
      if (prior != null) {
	      line.accept("Prior    " + timing(prior.context(), prior, now), "gray");
      }
      if (outside != null) line.accept("Outside    " + timing(outside, outsideReply, now), color(outsideReply));
      line.accept("Before    " + timing(before, beforeReply, now), color(beforeReply));
      line.accept("After    " + timing(after, afterReply, now), color(afterReply));
      for (FeedbackResult result : next) {
	      line.accept("Next    " + timing(result.context(), result, now), "gray");
      }
      if (outside != null) line.accept("Outside → Before    " + comparison(outsideReply, beforeReply), "white");
      line.accept("Before → After    " + comparison(beforeReply, afterReply), "white");
    }
    FeedbackEvent oldest = feedback.oldestPending();
    String age = oldest == null ? "" : "    Oldest #" + oldest.sequence() + "  " + ms(now - oldest.requestedNanos()) + " ms";
    line.accept("Recent feedback    " + feedback.pendingCount() + " pending" + age, "white");
    FeedbackResult previous = lastEvictedReply;
    for (FeedbackResult result : recent) {
      String gap = previous == null || !result.measured() ? "" : "    Gap " + ms(result.receivedNanos() - previous.receivedNanos()) + " ms";
      line.accept(label(result.context()) + "    " + outcome(result) + gap, color(result));
      if (result.measured()) {
	      previous = result;
      }
    }
  }

  private String title(FeedbackEvent context) {
    String title = context.source().lookupName() + (context.onGround() ? "    Ground" : "    Air");
    if (context.entityId() != null) {
	    title += "    Entity " + context.entityId();
    }
    Motion motion = context.motion();
    if (motion != null) {
      title += "    Motion " + formatDouble(motion.motionX(), 3) + " " + formatDouble(motion.motionY(), 3)
        + " " + formatDouble(motion.motionZ(), 3);
    }
    return title;
  }

  private String comparison(FeedbackResult first, FeedbackResult last) {
    if (first == null || last == null) {
	    return "Waiting for replies";
    }
    if (!first.measured() || !last.measured()) {
	    return "Missing reply    RTT change unavailable";
    }
    long gap = last.receivedNanos() - first.receivedNanos();
    long delta = last.rttNanos() - first.rttNanos();
    return "RTT change " + (delta > 0 ? "+" : "") + ms(delta) + " ms    Reply gap " + ms(gap)
      + " ms    Client ticks " + (last.clientTick() - first.clientTick());
  }

  private String timing(FeedbackEvent context, FeedbackResult result, long now) {
    long origin = (outside == null ? before : outside).requestedNanos();
    String reply = result != null && result.measured() ? ms(result.receivedNanos() - origin) : "—";
    String elapsed = result == null ? " " + ms(now - context.requestedNanos()) + " ms" : "";
    return label(context) + "    " + ms(context.requestedNanos() - origin) + " → " + reply + "    " + outcome(result) + elapsed;
  }

  private String label(FeedbackEvent context) {
    String external = context.position() == FeedbackPosition.EXTERNAL ? " external" : "";
    return "#" + context.sequence() + " " + context.transport() + external;
  }

  private String color(FeedbackResult result) {
    return result == null ? "yellow" : result.measured() ? "aqua" : "red";
  }

  private String outcome(FeedbackResult result) {
    if (result == null) {
	    return "pending";
    }
    return result.measured() ? "RTT " + ms(result.rttNanos()) + " ms" : "emulated";
  }

  private String ms(long nanos) {
    return formatDouble(nanos / 1_000_000.0, 2);
  }
}
