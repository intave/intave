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

package de.jpx3.intave.cloud;

import de.jpx3.intave.cloud.protocol.CloudToken;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.util.NetUtil;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.util.StringJoiner;
import java.util.function.LongSupplier;

import static java.util.concurrent.TimeUnit.NANOSECONDS;

final class ConnectionDiagnostics extends ChannelDuplexHandler {
	private static final int MAX_REASON_LENGTH = 1024;

	private final CloudToken token;
	private final LongSupplier nanoTime;
	private final long attemptStart;
	private volatile InetAddress resolvedAddress;
	private long connectStart;
	private long connectedAt;
	private long lastRead = Long.MIN_VALUE;
	private boolean initialWriteComplete;

	ConnectionDiagnostics(CloudToken token, LongSupplier nanoTime) {
		this.token = token;
		this.nanoTime = nanoTime;
		this.attemptStart = nanoTime.getAsLong();
	}

	@Override
	public void connect(ChannelHandlerContext context, SocketAddress remote, SocketAddress local, ChannelPromise promise) {
		// Bootstrap resolves the address before invoking the outbound pipeline. Keep it even if TCP fails.
		if (remote instanceof InetSocketAddress) {
			connectStart = nanoTime.getAsLong();
			resolvedAddress = ((InetSocketAddress) remote).getAddress();
		}
		context.connect(remote, local, promise);
	}

	@Override
	public void channelActive(ChannelHandlerContext context) {
		connectedAt = nanoTime.getAsLong();
		context.fireChannelActive();
	}

	@Override
	public void channelRead(ChannelHandlerContext context, Object message) {
		lastRead = nanoTime.getAsLong();
		context.fireChannelRead(message);
	}

	@Override
	public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
		// Observe the socket write after batching so a queued hello still counts as unsent.
		if (!initialWriteComplete && promise != context.voidPromise()) {
			promise.addListener(result -> {
				if (result.isSuccess()) initialWriteComplete = true;
			});
		}
		context.write(message, promise);
	}

	String failed(String event, Throwable cause) {
		InetAddress address = resolvedAddress;
		long now = nanoTime.getAsLong();
		StringJoiner details = endpoint(address, cause);
		details.add("attempt lasted " + duration(now - attemptStart));
		if (address != null) {
			details.add("TCP connect lasted " + duration(now - connectStart));
		}
		return report(event, details, cause == null ? null : Session.describeFailure(cause));
	}

	String closed(Session session, String reason, Throwable cause) {
		InetAddress address = resolvedAddress;
		long now = nanoTime.getAsLong();
		StringJoiner details = endpoint(address, null);
		if (address != null) {
			details.add("TCP connect took " + duration(connectedAt - connectStart));
		}
		details.add("connected for " + duration(now - connectedAt));
		details.add(lastRead == Long.MIN_VALUE ? "no incoming data" : "last read " + duration(now - lastRead) + " ago");
		boolean started = session.started();
		if (started) {
			details.add("received " + session.receivedBytes() + " B");
			details.add("sent " + session.sentBytes() + " B");
		}
		if (reason == null) {
			reason = cause == null ? silentClose(session) : Session.describeFailure(cause);
		}
		return report("Connection closed during " + (started ? "active session" : "handshake"), details, reason);
	}

	private String silentClose(Session session) {
		if (session.started()) {
			if (session.receivedBytes() == 0) {
				return "Intave sent the encryption confirmation but received no encrypted data or disconnect reason";
			}
			return "The connection ended without a disconnect message or an exception";
		}
		if (lastRead != Long.MIN_VALUE) {
			return "Intave received handshake data, then the connection closed without a disconnect message or an exception";
		}
		if (initialWriteComplete) {
			return "Intave sent the initial handshake but received no reply or disconnect reason";
		}
		return "The connection closed before Intave finished sending the initial handshake. No disconnect reason was received";
	}

	private StringJoiner endpoint(InetAddress address, Throwable cause) {
		StringJoiner details = new StringJoiner(", ").add(token.domain() + ":" + token.port());
		if (NetUtil.isValidIpV4Address(token.domain()) || NetUtil.isValidIpV6Address(token.domain())) {
			return details.add("DNS not required (IP literal)");
		}
		if (address != null) {
			return details.add("DNS resolved to " + address.getHostAddress());
		}
		for (int depth = 0; cause != null && depth < 6; depth++, cause = cause.getCause()) {
			if (cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) {
				return details.add("DNS resolution failed");
			}
		}
		return details.add("DNS result unavailable");
	}

	private String report(String event, StringJoiner details, String reason) {
		String summary = "[Cloud] " + event + " (" + details + ")";
		return reason == null ? summary : summary + ". " + safeReason(reason);
	}

	private String safeReason(String reason) {
		String secret = new String(token.token(), StandardCharsets.UTF_8);
		if (!secret.isEmpty()) {
			reason = reason.replace(secret, "[redacted]");
		}
		if (reason.length() > MAX_REASON_LENGTH) {
			reason = reason.substring(0, MAX_REASON_LENGTH) + "...";
		}
		return reason.replace('\r', ' ').replace('\n', ' ');
	}

	private static String duration(long nanos) {
		long millis = NANOSECONDS.toMillis(nanos);
		if (millis < 1000) {
			return millis + " ms";
		}
		if (millis < 60_000) {
			return millis / 1000.0 + " s";
		}
		return longDuration(millis / 1000);
	}

	static String retryDelay(long ticks) {
		if (ticks < 20 * 60) return ticks / 20.0 + " seconds";
		if (ticks % (20 * 3600) == 0) return ticks / (20 * 3600) + " h";
		if (ticks % (20 * 60) == 0) return ticks / (20 * 60) + " min";
		return longDuration(ticks / 20);
	}

	private static String longDuration(long seconds) {
		long minutes = seconds / 60;
		long hours = minutes / 60;
		String remainder = minutes % 60 + " min " + seconds % 60 + " s";
		return hours == 0 ? remainder : hours + " h " + remainder;
	}
}
