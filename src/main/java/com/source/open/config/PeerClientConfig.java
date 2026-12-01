package com.source.open.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * One shared RestClient for talking to peer sync nodes, instead of
 * SyncService and NetworkController each building their own identical
 * instance. Peer base URLs are only known at runtime (one per registered
 * InstanceNode), so this stays a plain RestClient rather than a
 * @HttpExchange interface, which needs a fixed base URL per client.
 */
@Configuration
public class PeerClientConfig {

	@Bean
	public RestClient peerRestClient() {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(2000);
		factory.setReadTimeout(2000);
		return RestClient.builder().requestFactory(factory).build();
	}
}
