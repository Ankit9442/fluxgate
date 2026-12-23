package com.fluxgate.gateway.ssrf;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;

import io.netty.resolver.AddressResolver;
import io.netty.resolver.AddressResolverGroup;
import io.netty.resolver.InetNameResolver;
import io.netty.resolver.InetSocketAddressResolver;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.Promise;
import reactor.core.scheduler.Schedulers;

/**
 * Looks a host up once and hands exactly the checked addresses to the connection, so DNS cannot
 * answer differently between the check and the connect.
 */
class GuardedResolverGroup extends AddressResolverGroup<InetSocketAddress> {

    private final HostResolver resolver;
    private final TargetPolicy policy;

    GuardedResolverGroup(HostResolver resolver, TargetPolicy policy) {
        this.resolver = resolver;
        this.policy = policy;
    }

    @Override
    protected AddressResolver<InetSocketAddress> newResolver(EventExecutor executor) {
        var names = new InetNameResolver(executor) {
            @Override
            protected void doResolve(String host, Promise<InetAddress> promise) {
                Schedulers.boundedElastic().schedule(() -> {
                    try {
                        promise.setSuccess(lookup(host).getFirst());
                    }
                    catch (Exception ex) {
                        promise.setFailure(ex);
                    }
                });
            }

            @Override
            protected void doResolveAll(String host, Promise<List<InetAddress>> promise) {
                Schedulers.boundedElastic().schedule(() -> {
                    try {
                        promise.setSuccess(lookup(host));
                    }
                    catch (Exception ex) {
                        promise.setFailure(ex);
                    }
                });
            }
        };
        return new InetSocketAddressResolver(executor, names);
    }

    private List<InetAddress> lookup(String host) throws Exception {
        var checked = new ArrayList<InetAddress>();
        for (InetAddress address : resolver.resolve(host)) {
            // One internal address rejects the whole answer
            if (!policy.permits(host, address)) {
                throw new SsrfBlockedException(host);
            }
            checked.add(InetAddress.getByAddress(host, address.getAddress()));
        }
        if (checked.isEmpty()) {
            throw new java.net.UnknownHostException(host);
        }
        return checked;
    }
}
