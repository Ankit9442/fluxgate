package com.fluxgate.gateway.ssrf;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

/** The last check, on the address actually being dialled. It also covers IP literals. */
class ConnectGuard extends ChannelOutboundHandlerAdapter {

    private final TargetPolicy policy;

    ConnectGuard(TargetPolicy policy) {
        this.policy = policy;
    }

    @Override
    public void connect(ChannelHandlerContext context, SocketAddress remote, SocketAddress local,
            ChannelPromise promise) {
        if (remote instanceof InetSocketAddress target && !target.isUnresolved()
                && policy.permits(target.getHostString(), target.getAddress())) {
            context.connect(remote, local, promise);
        }
        else {
            promise.setFailure(new SsrfBlockedException(String.valueOf(remote)));
        }
    }
}
