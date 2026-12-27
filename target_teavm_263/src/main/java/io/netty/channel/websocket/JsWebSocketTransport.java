// minecraft-web by chiikabu (https://github.com/chiikabu)

package io.netty.channel.websocket;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import java.io.IOException;
import java.net.InetSocketAddress;
import net.minecraft.client.web.LanServers;
import org.teavm.jso.JSBody;

public final class JsWebSocketTransport {
	public static ChannelFuture connect(final String host, final int port, final ChannelHandler initializer) {
		String trimmed = host == null ? "" : host.trim();
		if (trimmed.indexOf("://") >= 0) {
			return EaglerWsSession.connect(trimmed, port, initializer);
		}
		if (LanServers.isP2pAddress(trimmed, port)) {
			return JsWispTransport.connect(trimmed, port, initializer);
		}
		// Normal servers are reachable only through a WebSocket endpoint
		// (an explicit ws:// or wss:// URL, or a self-hosted gateway speaking
		// the same endpoint on host:port). No Relay, WISP or raw-TCP fallback.
		return connectDirectWebSocket(trimmed, port, initializer);
	}

	private static ChannelFuture connectDirectWebSocket(final String host, final int port, final ChannelHandler initializer) {
		final boolean secure = pageIsSecure();
		// Browsers allow ws:// to loopback even from https:// pages; remote hosts on https:// require wss://.
		final String scheme = (secure && !isLoopbackHost(host)) ? "wss://" : "ws://";
		final String formattedHost = formatHostForUrl(host);
		final String uri = scheme + formattedHost + ":" + port + "/";
		final String clearFailure = relaylessErrorMessage(formattedHost, port, secure && !isLoopbackHost(host));
		ChannelHandler wrapped = new ChannelInitializer<Channel>() {
			@Override
			protected void initChannel(final Channel ch) throws Exception {
				if (initializer != null) {
					ch.pipeline().addLast(initializer);
				}
				ch.pipeline().addFirst("relayless_error", new ChannelInboundHandlerAdapter() {
					private boolean receivedAny;

					@Override
					public void channelRead(final ChannelHandlerContext ctx, final Object msg) throws Exception {
						this.receivedAny = true;
						ctx.fireChannelRead(msg);
					}

					@Override
					public void exceptionCaught(final ChannelHandlerContext ctx, final Throwable cause) throws Exception {
						if (!this.receivedAny && cause instanceof IOException) {
							ctx.fireExceptionCaught(new IOException(clearFailure, cause));
							return;
						}
						ctx.fireExceptionCaught(cause);
					}
				});
			}
		};
		return EaglerWsSession.connect(uri, port, wrapped);
	}

	public static String relaylessErrorMessage(final String host, final int port) {
		return relaylessErrorMessage(host, port, false);
	}

	public static String relaylessErrorMessage(final String host, final int port, final boolean tlsRequired) {
		if (tlsRequired) {
			return "Cannot reach " + host + ":" + port + " over plain ws:// from an HTTPS page. "
				+ "Use a wss:// gateway URL, or use Direct P2P LAN for loopback hosting.";
		}
		return "Cannot reach " + host + ":" + port + " through a WebSocket endpoint. "
			+ "Start a compatible WebSocket gateway on that address, or use a wss:// or ws:// gateway URL.";
	}

	/** Wraps bare IPv6 literals (containing ':') in brackets for valid RFC 3986 WebSocket URLs. */
	public static String formatHostForUrl(final String host) {
		if (host == null) {
			return "";
		}
		String h = host.trim();
		if (h.indexOf(':') >= 0 && !(h.startsWith("[") && h.endsWith("]"))) {
			return "[" + h + "]";
		}
		return h;
	}

	private static boolean isLoopbackHost(final String host) {
		String low = host.toLowerCase(java.util.Locale.ROOT);
		if (low.startsWith("[") && low.endsWith("]") && low.length() > 2) {
			low = low.substring(1, low.length() - 1);
		}
		return "localhost".equals(low) || "127.0.0.1".equals(low) || "::1".equals(low) || "0:0:0:0:0:0:0:1".equals(low);
	}

	@JSBody(script = "try { return String(globalThis.location && globalThis.location.protocol) === 'https:'; }"
		+ " catch (e) { return false; }")
	private static native boolean pageIsSecure();
}
