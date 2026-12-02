package com.source.open.controller;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.source.open.dto.FileMeta;
import com.source.open.service.FileService;
import com.source.open.service.NetworkTrafficService;
import com.source.open.service.StorageService;
import com.source.open.service.TransferHistoryService;
import com.source.open.service.ZipStreamService;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-layer regression coverage for the path-traversal and Range fixes made
 * earlier this session - a slice test exercises the real request dispatch
 * (MockMvc), not just the underlying method, matching Backlog item 34.
 */
@WebMvcTest(FileController.class)
class FileControllerWebMvcTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private FileService fs;

	@MockitoBean
	private StorageService storageService;

	@MockitoBean
	private TransferHistoryService transferHistoryService;

	@MockitoBean
	private SimpMessagingTemplate messagingTemplate;

	@MockitoBean
	private ZipStreamService zipStreamService;

	// Pulled in transitively because TrafficTrackingFilter (a @Component
	// Filter) is registered in every web slice context, not just this one.
	@MockitoBean
	private NetworkTrafficService networkTrafficService;

	@Test
	void renameRejectsBlankDestination() throws Exception {
		mockMvc.perform(put("/files/rename").param("filecode", "abc").param("newRelativePath", ""))
				.andExpect(status().isBadRequest());
	}

	@Test
	void zipFolderRejectsANonDirectoryPath(@TempDir Path appDir) throws Exception {
		Path file = Files.writeString(appDir.resolve("a.txt"), "hello");
		when(fs.getAppDir()).thenReturn(appDir);

		mockMvc.perform(get("/zip-folder").param("path", "a.txt")).andExpect(status().isBadRequest());

		// sanity: the file really does exist as a plain file, not a directory
		assertThat(Files.isRegularFile(file)).isTrue();
	}

	@Test
	void malformedRangeHeaderReturns416(@TempDir Path appDir) throws Exception {
		Path file = Files.writeString(appDir.resolve("a.txt"), "hello world");
		LinkedHashMap<String, FileMeta> localFiles = new LinkedHashMap<>();
		localFiles.put("code1",
				FileMeta.builder().name("a.txt").path(file).sizeInBytes(Files.size(file)).lastModifiedEpoch(0)
						.build());
		when(fs.getLocalFiles()).thenReturn(localFiles);

		mockMvc.perform(get("/download").param("filecode", "code1").header(HttpHeaders.RANGE, "bytes=abc"))
				.andExpect(status().is(416));
	}

	@Test
	void validRangeHeaderReturns206(@TempDir Path appDir) throws Exception {
		Path file = Files.writeString(appDir.resolve("a.txt"), "hello world");
		LinkedHashMap<String, FileMeta> localFiles = new LinkedHashMap<>();
		localFiles.put("code1",
				FileMeta.builder().name("a.txt").path(file).sizeInBytes(Files.size(file)).lastModifiedEpoch(0)
						.build());
		when(fs.getLocalFiles()).thenReturn(localFiles);

		mockMvc.perform(get("/download").param("filecode", "code1").header(HttpHeaders.RANGE, "bytes=0-3"))
				.andExpect(status().isPartialContent());
	}

	@Test
	void uploadChunkRejectsWhenTargetFileAlreadyExists(@TempDir Path appDir) throws Exception {
		Files.writeString(appDir.resolve("existing.txt"), "already here");
		when(fs.getAppDir()).thenReturn(appDir);
		when(fs.getData()).thenReturn(appDir);

		MockMultipartFile chunk = new MockMultipartFile("file", "existing.txt", "text/plain", "new content".getBytes());

		// Previously this silently no-op'd the merge while still reporting
		// "Upload complete" (200) - the pre-existing file was left untouched
		// but the client had no way to tell its upload didn't actually happen.
		mockMvc.perform(multipart("/upload/chunk").file(chunk).param("filename", "existing.txt")
				.param("relativePath", "").param("chunkIndex", "0").param("totalChunks", "1")
				.param("uuid", "conflict-test-uuid")).andExpect(status().isConflict());

		assertThat(Files.readString(appDir.resolve("existing.txt"))).isEqualTo("already here");
	}
}
