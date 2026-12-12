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

import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.*;

final class HandlerPlacementTest {
  @Test
  void checksLiveNeighborsAndAnchorPriorityOnNativeAndWrappedPipelines() {
    EmbeddedChannel channel = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
    try {
      ChannelPipeline pipeline = channel.pipeline();
      ChannelPipeline wrapped = (ChannelPipeline) Proxy.newProxyInstance(
        ChannelPipeline.class.getClassLoader(), new Class<?>[]{ChannelPipeline.class},
        (proxy, method, args) -> method.invoke(pipeline, args)
      );
      pipeline.addLast("receiver", new ChannelInboundHandlerAdapter());
      pipeline.addLast("decoder", new ChannelInboundHandlerAdapter());
      HandlerPlacement placement = HandlerPlacement.beforeDecoder("receiver", pipeline);
      for (ChannelPipeline view : new ChannelPipeline[]{pipeline, wrapped}) {
        assertTrue(placement.isCurrent(view));
        pipeline.addBefore("decoder", "intervening", new ChannelInboundHandlerAdapter());
        assertFalse(placement.isCurrent(view));
        pipeline.remove("intervening");
        assertTrue(placement.isCurrent(view));
        pipeline.addLast("via-decoder", new ChannelInboundHandlerAdapter());
        assertFalse(placement.isCurrent(view));
        pipeline.remove("via-decoder");
        pipeline.replace("decoder", "decoder", new ChannelInboundHandlerAdapter());
        assertTrue(placement.isCurrent(view));
      }
      pipeline.remove("receiver");
      assertFalse(placement.isCurrent(pipeline));
      assertFalse(placement.isCurrent(wrapped));
    } finally {
      channel.finish();
    }
  }
}
