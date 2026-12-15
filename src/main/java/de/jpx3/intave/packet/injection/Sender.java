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

package de.jpx3.intave.packet.injection;

import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.PacketType;
import io.netty.buffer.ByteBuf;
import io.netty.channel.*;
import io.netty.util.ReferenceCountUtil;

import java.nio.channels.ClosedChannelException;
import java.util.List;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_7_10;

@ChannelHandler.Sharable
final class Sender extends ChannelDuplexHandler {
	private final HandlerPlacement placement;
	private final Binding binding;

	Sender(HandlerPlacement placement, Binding binding) {
		this.placement = placement;
		this.binding = binding;
	}

	Binding binding() {
		return binding;
	}

	void send(ChannelPipeline pipeline, ByteBuf packet, ChannelPromise promise, boolean filter, PacketType type) {
		ChannelHandlerContext context;
		try {
			context = pipeline.context(this);
			if (context == null) {
				throw new IllegalStateException("Packet sender is no longer installed");
			}
			placement.repair(context, this);
			context = pipeline.context(this);
			if (!placement.isCurrent(pipeline)) {
				throw new IllegalStateException("Packet encoder is missing");
			}
		} catch (RuntimeException | Error failure) {
			packet.release();
			throw failure;
		}
		// These bytes already use the client's protocol. Skip Minecraft's and ViaVersion's encoders.
		if (filter) {
			write(context, packet, promise);
		} else {
			binding.recordPacket(type, packet.readableBytes());
			forward(context, packet, promise);
		}
		context.flush();
	}

	@Override
	public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
		if (binding.isDisconnecting()) {
			ReferenceCountUtil.release(message);
			if (promise != context.voidPromise()) {
				promise.tryFailure(new ClosedChannelException());
			}
			return;
		}
		if (!(message instanceof ByteBuf)) {
			context.write(message, promise);
			return;
		}

		ByteBuf original = (ByteBuf) message;
		if (!original.isReadable()) {
			// Encoders can emit empty writes. Preserve their promises without reading a packet header.
			context.write(original, promise);
			return;
		}
		if (this.placement.isCurrent(context.pipeline())) {
			List<ByteBuf> packets;
			try {
				packets = this.binding.onPacketSend(original);
			} catch (RuntimeException | Error failure) {
				original.release();
				throw failure;
			}
			if (packets.isEmpty()) {
				original.release();
				promise.trySuccess();
				return;
			}
			boolean forwardsOriginal = false;
			for (ByteBuf packet : packets) {
				if (packet == original) {
					forwardsOriginal = true;
					break;
				}
			}
			if (!forwardsOriginal) {
				original.release();
			}
			if (packets.size() == 1 || promise == context.voidPromise()) {
				for (ByteBuf packet : packets) {
					forward(context, packet, promise);
				}
			} else {
				// PromiseCombiner is unavailable on the Netty versions shipped with older servers.
				ChannelFutureListener completion = new ChannelFutureListener() {
					private int remaining = packets.size();
					private Throwable failure;

					@Override
					public void operationComplete(ChannelFuture future) {
						if (!future.isSuccess() && this.failure == null) {
							this.failure = future.cause();
						}
						if (--this.remaining == 0) {
							if (this.failure == null) {
								promise.trySuccess();
							} else {
								promise.tryFailure(this.failure);
							}
						}
					}
				};
				for (ByteBuf packet : packets) {
					forward(context, packet, context.newPromise()).addListener(completion);
				}
			}
			return;
		} else if (this.placement.isSeparatedFromAnchorBy(context.pipeline(), "compress")) {
			// ViaRewind replaces "compress" with a pass-through encoder for protocol 5.
			// The first write after the pipeline moves already starts with the packet ID.
			if (binding.protocolVersion() == VER_1_7_10 && context.pipeline().context("via-encoder") != null) {
				writeAfterRepair(context, original, promise);
			} else {
				inspectCompressionEnvelope(context, original, promise);
			}
			return;
		} else {
			repairAfterCurrentMessage(context);
			if (placement.isBetweenFramingAndEncoder(context.pipeline())) {
				// This write bypasses subscriptions during repair, but still has a client packet header.
				binding.recordClientboundFrame(binding.connectionState(), original);
				forward(context, original, promise);
				return;
			}
		}
		context.write(message, promise);
	}

	@Override
	public void userEventTriggered(ChannelHandlerContext context, Object event) {
		context.fireUserEventTriggered(event);
		this.placement.repair(context, this);
	}

	private ChannelFuture forward(ChannelHandlerContext context, ByteBuf packet, ChannelPromise promise) {
		if (binding.isBundleDelimiter(packet)) {
			// The next write (including a reentrant one) must see the new state before flush.
			binding.onBundleDelimiterWrite();
			if (promise == context.voidPromise()) {
				promise = context.newPromise();
			}
			// After a lost delimiter the peer's framing state is no longer reliable.
			promise.addListener(ChannelFutureListener.CLOSE_ON_FAILURE);
		}
		return context.write(packet, promise);
	}

	private void repairAfterCurrentMessage(ChannelHandlerContext context) {
		context.executor().execute(() -> this.placement.repair(context, this));
	}

	private void inspectCompressionEnvelope(ChannelHandlerContext context, ByteBuf envelope, ChannelPromise promise) {
		final ByteBuf packet;
		try {
			packet = CompressionRescue.copyPacket(envelope);
		} catch (RuntimeException | Error failure) {
			envelope.release();
			this.binding.disconnectAfterDecodeFailure(PacketDirection.CLIENTBOUND, "Unreadable compression envelope");
			this.binding.logPacketFailure(PacketDirection.CLIENTBOUND, "decoding compression envelope for", failure);
			throw failure;
		}
		envelope.release();
		writeAfterRepair(context, packet, promise);
	}

	private void writeAfterRepair(ChannelHandlerContext context, ByteBuf packet, ChannelPromise promise) {
		try {
			this.placement.repair(context, this);
		} catch (RuntimeException | Error failure) {
			packet.release();
			throw failure;
		}
		// Re-enter before the encoder so subscriptions see the packet once and the
		// current compression handler processes any replacements.
		write(context.pipeline().context(this), packet, promise);
	}
}
