package com.source.open.util;

import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.source.open.payload.FileListJson;

import lombok.RequiredArgsConstructor;

/**
 * Fetches a peer's recursive file list, shared by SyncService and
 * NetworkController (previously each inlined the same RestClient call).
 * Split into its own bean so @Retryable actually applies - Spring AOP
 * doesn't intercept a method calling another annotated method on the same
 * instance (self-invocation bypasses the proxy).
 */
@Component
@RequiredArgsConstructor
public class PeerFileListClient {

	private final RestClient restClient;

	@Retryable(maxRetries = 2, delay = 500)
	public FileListJson fetchRecursiveFiles(String baseUrl) {
		return restClient.get().uri(baseUrl + "/files/recursive").retrieve().body(FileListJson.class);
	}
}
