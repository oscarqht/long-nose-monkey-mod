package com.longnosemonkey.paper.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

/**
 * Serves the Java resource pack over HTTP from inside the plugin (no external web server), bound
 * only to the configured addresses (by default the machine's Tailscale address and loopback).
 */
public final class PackService {
	/** Stable pack id, so clients replace an older copy of this pack instead of stacking it. */
	public static final UUID PACK_ID = UUID.nameUUIDFromBytes("longnosemonkey:java-pack".getBytes(StandardCharsets.UTF_8));

	private final byte[] pack;
	private final String sha1;
	private final Logger logger;
	private final List<HttpServer> servers = new ArrayList<>();
	private ExecutorService executor;
	private String url;

	public PackService(final byte[] pack, final Logger logger) {
		this.pack = pack;
		this.sha1 = PackGenerator.sha1(pack);
		this.logger = logger;
	}

	public static PackService fromResource(final InputStream in, final Logger logger) throws IOException {
		try (in) {
			return new PackService(in.readAllBytes(), logger);
		}
	}

	public String sha1() {
		return this.sha1;
	}

	public String path() {
		return "/longnosemonkey-" + this.sha1.substring(0, 12) + ".zip";
	}

	public String url() {
		return this.url;
	}

	public int size() {
		return this.pack.length;
	}

	/**
	 * Starts one HTTP listener per bind address. "tailscale" resolves to this machine's 100.64.0.0/10
	 * address. Returns the addresses actually bound.
	 */
	public List<String> start(final List<String> bindAddresses, final int port, final String publicHost) throws IOException {
		this.executor = Executors.newFixedThreadPool(2, r -> {
			Thread t = new Thread(r, "LongNoseMonkey-pack-http");
			t.setDaemon(true);
			return t;
		});
		String tailscale = tailscaleAddress();
		List<String> bound = new ArrayList<>();
		for (String raw : bindAddresses) {
			String host = "tailscale".equalsIgnoreCase(raw) ? tailscale : raw;
			if (host == null) {
				this.logger.warning("No Tailscale (100.64.0.0/10) address found; skipping bind address '" + raw + "'");
				continue;
			}
			if (bound.contains(host)) {
				continue;
			}
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName(host), port), 16);
			server.createContext("/", this::handle);
			server.setExecutor(this.executor);
			server.start();
			this.servers.add(server);
			bound.add(host);
		}
		String host = "tailscale".equalsIgnoreCase(publicHost) ? tailscale : publicHost;
		if (host == null) {
			host = bound.isEmpty() ? "127.0.0.1" : bound.get(0);
		}
		this.url = "http://" + host + ":" + port + path();
		return bound;
	}

	public void stop() {
		for (HttpServer server : this.servers) {
			server.stop(0);
		}
		this.servers.clear();
		if (this.executor != null) {
			this.executor.shutdownNow();
		}
	}

	private void handle(final HttpExchange exchange) throws IOException {
		try (exchange) {
			String method = exchange.getRequestMethod();
			String path = exchange.getRequestURI().getPath();
			boolean head = "HEAD".equals(method);
			if (!head && !"GET".equals(method)) {
				exchange.sendResponseHeaders(405, -1);
				return;
			}
			if (path.equals(path())) {
				exchange.getResponseHeaders().set("Content-Type", "application/zip");
				exchange.getResponseHeaders().set("Cache-Control", "public, max-age=31536000, immutable");
				exchange.getResponseHeaders().set("X-Pack-SHA1", this.sha1);
				exchange.sendResponseHeaders(200, head ? -1 : this.pack.length);
				if (!head) {
					try (OutputStream out = exchange.getResponseBody()) {
						out.write(this.pack);
					}
				}
				return;
			}
			if (path.equals("/sha1")) {
				byte[] body = (this.sha1 + "\n").getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "text/plain");
				exchange.sendResponseHeaders(200, head ? -1 : body.length);
				if (!head) {
					try (OutputStream out = exchange.getResponseBody()) {
						out.write(body);
					}
				}
				return;
			}
			exchange.sendResponseHeaders(404, -1);
		}
	}

	public URI uri() {
		return URI.create(this.url);
	}

	/** First IPv4 address in the Tailscale CGNAT range (100.64.0.0/10) on an up interface, or null. */
	public static String tailscaleAddress() {
		try {
			for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
				if (!nif.isUp()) {
					continue;
				}
				for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
					if (addr instanceof Inet4Address && isTailscale(addr.getAddress())) {
						return addr.getHostAddress();
					}
				}
			}
		} catch (IOException ignored) {
			// fall through
		}
		return null;
	}

	static boolean isTailscale(final byte[] ip) {
		return ip.length == 4 && (ip[0] & 0xFF) == 100 && (ip[1] & 0xC0) == 64;
	}
}
