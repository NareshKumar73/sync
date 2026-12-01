package com.source.open.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Shared RestClients for talking to peer sync nodes, instead of SyncService
 * and NetworkController each building their own identical instance. Peer
 * base URLs are only known at runtime (one per registered InstanceNode), so
 * these stay plain RestClients rather than a @HttpExchange interface, which
 * needs a fixed base URL per client.
 */
@Configuration
public class PeerClientConfig {

	// Pings and file-list fetches - fast-fail is correct here, a peer that
	// hasn't responded in 2s is as good as unreachable. @Primary so every
	// existing unqualified RestClient injection point keeps resolving to
	// this one now that a second RestClient bean exists below.
	@Bean
	@Primary
	public RestClient peerRestClient() {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(2000);
		factory.setReadTimeout(2000);
		return RestClient.builder().requestFactory(factory).build();
	}

	// Actual file content transfer during sync - a large file over a slow or
	// momentarily congested LAN link can easily stall for longer than 2s
	// between reads without the transfer having actually failed; reusing the
	// ping timeout here was aborting otherwise-healthy downloads.
	@Bean
	public RestClient peerFileTransferRestClient() {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(2000);
		factory.setReadTimeout(300_000);
		return RestClient.builder().requestFactory(factory).build();
	}
}
