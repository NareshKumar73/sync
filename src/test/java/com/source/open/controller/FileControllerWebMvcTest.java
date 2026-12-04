package com.source.open.controller;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

import com.source.open.dto.FileMeta;
import com.source.open.service.FileService;
import com.source.open.service.MetadataService;
import com.source.open.service.NetworkTrafficService;
import com.source.open.service.StorageService;
import com.source.open.service.ThumbnailService;
import com.source.open.service.TransferHistoryService;
import com.source.open.service.ZipStreamService;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

	@MockitoBean
	private ThumbnailService thumbnailService;

	@MockitoBean
	private MetadataService metadataService;

	// Pulled in transitively because TrafficTrackingFilter (a @Component
	// Filter) is registered in every web slice context, not just this one.
	@MockitoBean
	private NetworkTrafficService networkTrafficService;

	/**
	 * Laid out like the real app: root/data/shared. Escape attempts land in
	 * root/data or root, so snapshotting root catches anything written outside
	 * appDir (or anything written at all, for a request that should be rejected).
	 */
	@TempDir
	Path root;

	private Path appDir;

	@BeforeEach
	void layOutDataFolder() throws IOException {
		Path data = Files.createDirectories(root.resolve("data"));
		appDir = Files.createDirectories(data.resolve("shared"));
		Files.createDirectories(appDir.resolve("sub"));
		when(fs.getAppDir()).thenReturn(appDir);
		when(fs.getData()).thenReturn(data);
	}

	/**
	 * Every value here must be refused by any endpoint that turns it into a path
	 * under appDir: parent hops, a hop hidden behind a real folder, a sibling
	 * whose name starts with "shared" (catches a String.startsWith regression,
	 * where Path.startsWith compares whole segments), and an absolute path.
	 */
	private List<String> escapingPaths() {
		return List.of("../escaped", "sub/../../escaped", "../shared-evil", root.resolve("abs-escaped").toString());
	}

	private Set<Path> snapshot() throws IOException {
		try (Stream<Path> walk = Files.walk(root)) {
			return walk.collect(Collectors.toSet());
		}
	}

	private int statusOf(RequestBuilder request) throws Exception {
		return mockMvc.perform(request).andReturn().getResponse().getStatus();
	}

	private RequestBuilder chunk(String filename, String relativePath, String uuid) {
		return multipart("/upload/chunk").file(new MockMultipartFile("file", "x", "text/plain", "data".getBytes()))
				.param("filename", filename).param("relativePath", relativePath)
				.param("chunkIndex", "0").param("totalChunks", "1").param("uuid", uuid);
	}

	@Test
	void folderEndpointsRejectPathsOutsideAppDir() throws Exception {
		Set<Path> before = snapshot();

		for (String p : escapingPaths()) {
			assertThat(statusOf(post("/folder").param("relativePath", p))).as("POST /folder %s", p).isEqualTo(400);
			assertThat(statusOf(delete("/folder").param("path", p))).as("DELETE /folder %s", p).isEqualTo(400);
			assertThat(statusOf(put("/folder/rename").param("path", p).param("newRelativePath", "renamed")))
					.as("PUT /folder/rename %s", p).isEqualTo(400);
		}

		assertThat(snapshot()).isEqualTo(before);
		verify(fs, never()).moveToTrash(any());
		verify(fs, never()).move(any(), any());
	}

	@Test
	void sharedRootItselfCannotBeDeletedOrRenamed() throws Exception {
		for (String p : List.of("", ".", "sub/..")) {
			assertThat(statusOf(delete("/folder").param("path", p))).as("DELETE /folder '%s'", p).isEqualTo(400);
			assertThat(statusOf(put("/folder/rename").param("path", p).param("newRelativePath", "renamed")))
					.as("PUT /folder/rename '%s'", p).isEqualTo(400);
		}
		verify(fs, never()).moveToTrash(any());
		verify(fs, never()).move(any(), any());
	}

	@Test
	void zipFolderRejectsFoldersOutsideAppDirEvenWhenTheyExist() throws Exception {
		// Make every target real, so a 400 can only come from the containment
		// check, not from the "Not a folder" check behind it.
		for (String p : escapingPaths()) {
			Files.createDirectories(appDir.resolve(p).normalize());
			Files.writeString(appDir.resolve(p).normalize().resolve("secret.txt"), "secret");
		}

		for (String p : escapingPaths()) {
			assertThat(statusOf(get("/zip-folder").param("path", p))).as("GET /zip-folder %s", p).isEqualTo(400);
		}
	}

	@Test
	void chunkUploadRejectsUnsafeTargetFolderFilenameAndUuid() throws Exception {
		Set<Path> before = snapshot();

		for (String p : escapingPaths()) {
			assertThat(statusOf(chunk("ok.txt", p, "uuid-1"))).as("relativePath %s", p).isEqualTo(400);
		}
		for (String name : List.of("../escaped.txt", "sub/../../escaped.txt", "a/b.txt", "a\\b.txt", "..")) {
			assertThat(statusOf(chunk(name, "", "uuid-1"))).as("filename %s", name).isEqualTo(400);
		}
		for (String uuid : List.of("../escaped", "a/b", "a\\b", "..")) {
			assertThat(statusOf(chunk("ok.txt", "", uuid))).as("uuid %s", uuid).isEqualTo(400);
		}

		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void plainUploadRefusesFilenamesWithPathParts() throws Exception {
		Set<Path> before = snapshot();

		for (String name : List.of("../escaped.txt", "sub/../../escaped.txt", "a/b.txt", "a\\b.txt")) {
			MockMultipartFile part = new MockMultipartFile("file", name, "text/plain", "x".getBytes());
			assertThat(statusOf(multipart("/upload").file(part))).as("upload %s", name).isEqualTo(207);
		}

		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void nameTheOsCannotRepresentIsABadRequestNotAServerError() throws Exception {
		// NUL is refused by java.nio on every OS (unlike ':' or a trailing space, Windows-only).
		assertThat(statusOf(post("/folder").param("relativePath", "bad\u0000name"))).isEqualTo(400);
	}

	private RequestBuilder bulk(String url, String json) {
		return post(url).contentType(MediaType.APPLICATION_JSON).content(json);
	}

	private Map<String, FileMeta> indexed(Path... paths) {
		Map<String, FileMeta> map = new LinkedHashMap<>();
		for (Path p : paths) {
			map.put("code-" + p.getFileName(), FileMeta.builder().name(p.getFileName().toString()).path(p).build());
		}
		return map;
	}

	@Test
	void bulkDeleteTrashesKnownItemsAndReportsUnknownOnes() throws Exception {
		Path a = Files.writeString(appDir.resolve("a.txt"), "a");
		Path sub = appDir.resolve("sub");
		when(fs.getLocalFiles()).thenReturn(indexed(a, sub));

		mockMvc.perform(bulk("/files/bulk-delete", "{\"filecodes\":[\"code-a.txt\",\"code-sub\",\"real.txt\"]}"))
				.andExpect(status().is(207))
				.andExpect(jsonPath("$.done", hasSize(2)))
				.andExpect(jsonPath("$.failed", hasSize(1)));

		verify(fs).moveToTrash(a);
		verify(fs).moveToTrash(sub);
		verify(fs).refreshFileList();
	}

	@Test
	void bulkEndpointsRejectAnEmptySelection() throws Exception {
		assertThat(statusOf(bulk("/files/bulk-delete", "{\"filecodes\":[]}"))).isEqualTo(400);
		assertThat(statusOf(bulk("/files/bulk-move", "{\"filecodes\":[],\"destination\":\"sub\"}"))).isEqualTo(400);
	}

	@Test
	void bulkMoveRejectsDestinationsOutsideAppDir() throws Exception {
		Path a = Files.writeString(appDir.resolve("a.txt"), "a");
		when(fs.getLocalFiles()).thenReturn(indexed(a));
		for (String p : escapingPaths()) {
			Files.createDirectories(appDir.resolve(p).normalize()); // real folders: only containment can reject
		}

		for (String p : escapingPaths()) {
			String json = "{\"filecodes\":[\"code-a.txt\"],\"destination\":" + jsonString(p) + "}";
			assertThat(statusOf(bulk("/files/bulk-move", json))).as("bulk-move to %s", p).isEqualTo(400);
		}
		verify(fs, never()).move(any(), any());
	}

	@Test
	void bulkMoveMovesEachItemIntoTheDestinationKeepingItsName() throws Exception {
		Path a = Files.writeString(appDir.resolve("a.txt"), "a");
		when(fs.getLocalFiles()).thenReturn(indexed(a));

		mockMvc.perform(bulk("/files/bulk-move", "{\"filecodes\":[\"code-a.txt\"],\"destination\":\"sub\"}"))
				.andExpect(status().isOk());

		verify(fs).move(a, Path.of("sub", "a.txt").toString());
	}

	private static String jsonString(String s) {
		return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	@Test
	void unindexedCodesAreRejectedBeforeAnyFileIsTouched() throws Exception {
		// A real file that was never indexed: knowing its name or path must not
		// be enough to act on it - only a code the server handed out is.
		Files.writeString(appDir.resolve("real.txt"), "x");
		Set<Path> before = snapshot();

		for (String code : List.of("real.txt", "../escaped", "unknown")) {
			assertThat(statusOf(delete("/files").param("filecode", code))).as("DELETE /files %s", code).isEqualTo(404);
			assertThat(statusOf(put("/files/rename").param("filecode", code).param("newRelativePath", "x.txt")))
					.as("PUT /files/rename %s", code).isEqualTo(404);
			assertThat(statusOf(get("/download").param("filecode", code))).as("GET /download %s", code).isEqualTo(404);
			assertThat(statusOf(get("/thumbnail").param("filecode", code))).as("GET /thumbnail %s", code).isEqualTo(404);
			assertThat(statusOf(get("/metadata").param("filecode", code))).as("GET /metadata %s", code).isEqualTo(404);
			assertThat(statusOf(get("/metadata").param("trashcode", code))).as("GET /metadata trash %s", code).isEqualTo(404);
			assertThat(statusOf(get("/trash/preview").param("trashcode", code))).as("GET /trash/preview %s", code).isEqualTo(404);
			assertThat(statusOf(put("/trash/restore").param("trashcode", code))).as("PUT /trash/restore %s", code).isEqualTo(404);
			assertThat(statusOf(delete("/trash").param("trashcode", code))).as("DELETE /trash %s", code).isEqualTo(404);
		}

		assertThat(snapshot()).isEqualTo(before);
		verify(fs, never()).moveToTrash(any());
		verify(fs, never()).move(any(), any());
		verify(fs, never()).restoreFromTrash(any(), anyBoolean());
		verify(fs, never()).deleteFromTrash(any());
	}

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
