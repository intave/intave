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

package de.jpx3.intave.cloud.protocol.pipeline;

import ac.intave.cloud.protocol.pipeline.Batching;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.cloud.Session;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.timeout.ReadTimeoutException;

import java.io.IOException;

public final class Errors extends ChannelInboundHandlerAdapter {
  private final Session session;

  public Errors(Session session) {
    this.session = session;
  }

  @Override
  public void exceptionCaught(ChannelHandlerContext context, Throwable throwable) {
    if (rootCause(throwable) instanceof ReadTimeoutException) {
      session.recordCloseReason("Read timeout after " + Session.READ_TIMEOUT_SECONDS + " seconds without incoming data");
    } else {
      session.recordCloseReason("Network pipeline failed (" + Session.describeFailure(throwable)
        + ", handlers: " + context.pipeline().names() + ")");
    }
    // Batching.close flushes pending writes. After a socket error, let channelInactive
    // fail their promises instead of attempting another write to the broken transport.
    ChannelHandlerContext batching = throwable instanceof IOException ? context.pipeline().context(Batching.class) : null;
    ChannelHandlerContext closeFrom = batching != null ? batching : context;
    closeFrom.close().addListener(closeFuture -> {
      if (!closeFuture.isSuccess()) {
        IntaveLogger.logger().error(
          "[Cloud] Failed to close the broken cloud connection: "
            + Session.describeFailure(closeFuture.cause())
        );
      }
    });
  }

  private static Throwable rootCause(Throwable throwable) {
    Throwable root = throwable;
    while (root.getCause() != null && root.getCause() != root) {
      root = root.getCause();
    }
    return root;
  }
}
