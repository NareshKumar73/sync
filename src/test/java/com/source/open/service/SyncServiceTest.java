package com.source.open.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.source.open.dto.FileMeta;
import com.source.open.entity.InstanceNode;
import com.source.open.repository.InstanceNodeRepository;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SyncServiceTest {

	@TempDir
	Path appDir;

	private SyncService newSyncService() {
		FileService fs = mock(FileService.class);
		when(fs.getAppDir()).thenReturn(appDir);
		return new SyncService(fs, mock(InstanceNodeRepository.class), mock(TransferHistoryService.class),
				mock(SimpMessagingTemplate.class), mock(RestClient.class), mock(PeerFileListClient.class));
	}

	private FileMeta file(String relativePath, long sizeInBytes, long lastModifiedEpoch) {
		return FileMeta.builder().relativePath(relativePath).directory(false).sizeInBytes(sizeInBytes)
				.lastModifiedEpoch(lastModifiedEpoch).build();
	}

	@Test
	void matchingSizeAndTimeIsNotAConflict() {
		SyncService sync = newSyncService();
		FileMeta remote = file("a.txt", 10, 1000);
		FileMeta local = file("a.txt", 10, 1000);

		sync.processRemoteFiles("http://peer", List.of(remote), Map.of("a.txt", local));

		assertThat(sync.getConflicts()).isEmpty();
	}

	@Test
	void differentSizeIsRecordedAsConflict() {
		SyncService sync = newSyncService();
		FileMeta remote = file("a.txt", 20, 1000);
		FileMeta local = file("a.txt", 10, 1000);

		sync.processRemoteFiles("http://peer", List.of(remote), Map.of("a.txt", local));

		assertThat(sync.getConflicts()).containsKey("a.txt");
	}

	@Test
	void modifiedTimeWithinTwoSecondToleranceIsNotAConflict() {
		SyncService sync = newSyncService();
		FileMeta remote = file("a.txt", 10, 2500);
		FileMeta local = file("a.txt", 10, 1000);

		sync.processRemoteFiles("http://peer", List.of(remote), Map.of("a.txt", local));

		assertThat(sync.getConflicts()).isEmpty();
	}

	@Test
	void modifiedTimeBeyondToleranceIsRecordedAsConflict() {
		SyncService sync = newSyncService();
		FileMeta remote = file("a.txt", 10, 5000);
		FileMeta local = file("a.txt", 10, 1000);

		sync.processRemoteFiles("http://peer", List.of(remote), Map.of("a.txt", local));

		assertThat(sync.getConflicts()).containsKey("a.txt");
	}

	@Test
	void remoteDirectoryOutsideSharedFolderIsRejected() {
		SyncService sync = newSyncService();
		FileMeta evilDir = FileMeta.builder().relativePath("../outside-" + System.nanoTime()).directory(true).build();

		sync.processRemoteFiles("http://peer", List.of(evilDir), Map.of());

		Path escaped = appDir.resolve(evilDir.getRelativePath()).normalize();
		assertThat(Files.exists(escaped)).isFalse();
	}

	@Test
	void remoteFileOutsideSharedFolderIsNeitherDownloadedNorCreated() {
		FileService fs = mock(FileService.class);
		when(fs.getAppDir()).thenReturn(appDir);
		// A real data dir lets a regressed guard get as far as createDirectories,
		// so the assertions below would see the escape instead of an early NPE.
		when(fs.getData()).thenReturn(appDir);
		SyncService sync = new SyncService(fs, mock(InstanceNodeRepository.class), mock(TransferHistoryService.class),
				mock(SimpMessagingTemplate.class), mock(RestClient.class), mock(PeerFileListClient.class));
		long n = System.nanoTime();
		List<FileMeta> evil = List.of(
				file("../escaped-" + n + "/x.txt", 1, 0),
				file("../" + appDir.getFileName() + "-evil-" + n + "/x.txt", 1, 0), // shares appDir's name as a prefix
				file(appDir.resolveSibling("abs-escaped-" + n).resolve("x.txt").toString(), 1, 0));

		sync.processRemoteFiles("http://peer", evil, Map.of());

		for (FileMeta f : evil) {
			assertThat(appDir.resolve(f.getRelativePath()).normalize().getParent()).as(f.getRelativePath()).doesNotExist();
		}
		assertThat(sync.getConflicts()).isEmpty();
	}

	@Test
	void remoteDirectoryInsideSharedFolderIsCreated() {
		SyncService sync = newSyncService();
		FileMeta okDir = FileMeta.builder().relativePath("subdir").directory(true).build();

		sync.processRemoteFiles("http://peer", List.of(okDir), Map.of());

		assertThat(Files.isDirectory(appDir.resolve("subdir"))).isTrue();
	}

	@Test
	void resolveConflictRejectsBaseUrlNotMatchingARegisteredNode() {
		FileService fs = mock(FileService.class);
		when(fs.getAppDir()).thenReturn(appDir);
		InstanceNodeRepository nodeRepository = mock(InstanceNodeRepository.class);
		when(nodeRepository.findAll()).thenReturn(List.of()); // no registered peers
		SyncService sync = new SyncService(fs, nodeRepository, mock(TransferHistoryService.class),
				mock(SimpMessagingTemplate.class), mock(RestClient.class), mock(PeerFileListClient.class));

		FileMeta remote = file("a.txt", 20, 1000);
		FileMeta local = file("a.txt", 10, 1000);
		sync.processRemoteFiles("http://peer", List.of(remote), Map.of("a.txt", local));
		assertThat(sync.getConflicts()).containsKey("a.txt");

		// Without this guard, resolveConflict would make the server issue an
		// outbound request to whatever baseUrl the caller supplies (SSRF).
		sync.resolveConflict("a.txt", "http://attacker.example.com:9999");

		assertThat(sync.getConflicts()).containsKey("a.txt");
	}

	@Test
	void resolveConflictLeavesConflictInPlaceWhenDownloadFails() {
		FileService fs = mock(FileService.class);
		when(fs.getAppDir()).thenReturn(appDir);
		when(fs.getData()).thenReturn(appDir);
		InstanceNode node = new InstanceNode();
		node.setIpAddress("127.0.0.1");
		node.setPort(9005);
		InstanceNodeRepository nodeRepository = mock(InstanceNodeRepository.class);
		when(nodeRepository.findAll()).thenReturn(List.of(node));
		SyncService sync = new SyncService(fs, nodeRepository, mock(TransferHistoryService.class),
				mock(SimpMessagingTemplate.class), mock(RestClient.class), mock(PeerFileListClient.class));

		FileMeta remote = file("a.txt", 20, 1000);
		FileMeta local = file("a.txt", 10, 1000);
		sync.processRemoteFiles("http://127.0.0.1:9005", List.of(remote), Map.of("a.txt", local));
		assertThat(sync.getConflicts()).containsKey("a.txt");

		// The @Autowired fileTransferRestClient field is never set outside a
		// Spring context, so the actual download attempt inside downloadFile()
		// fails (NPE, caught internally and turned into a false return) -
		// exercising exactly the "download failed" path resolveConflict() must
		// not treat as resolved.
		sync.resolveConflict("a.txt", "http://127.0.0.1:9005");

		assertThat(sync.getConflicts()).containsKey("a.txt");
	}
}
