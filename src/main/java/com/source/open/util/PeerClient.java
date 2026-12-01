package com.source.open.util;

import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * Shared peer-connectivity check, previously copy-pasted identically in
 * SyncService and NetworkController.
 */
public final class PeerClient {

	private PeerClient() {
	}

	public static boolean isReachable(RestClient restClient, String ip, Integer port) {
		try {
			String url = "http://" + ip + ":" + port + "/api/ping";
			ResponseEntity<String> response = restClient.get().uri(url).retrieve().toEntity(String.class);
			return response.getStatusCode().is2xxSuccessful();
		} catch (Exception e) {
			return false;
		}
	}
}
