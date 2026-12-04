package com.source.open.controller;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import com.source.open.dto.BulkFileRequest;
import com.source.open.dto.FileListJson;
import com.source.open.dto.FileMeta;
import com.source.open.dto.FileRequest;
import com.source.open.service.FileService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;

@Log4j2
@RequiredArgsConstructor
@RestController
public class FileController {

	private final FileService fs;
	private final com.source.open.service.StorageService storageService;
	private final com.source.open.service.TransferHistoryService transferHistoryService;
	private final SimpMessagingTemplate messagingTemplate;
	private final com.source.open.service.ZipStreamService zipStreamService;
	private final com.source.open.service.ThumbnailService thumbnailService;
	private final com.source.open.service.MetadataService metadataService;

	@GetMapping("/files")
	public ResponseEntity<FileListJson> fileList() {

		List<FileMeta> metaList = fs.listDirectory(null);

		return ResponseEntity.ok(new FileListJson(metaList, metaList.size()));
	}

	@GetMapping("/files/recursive")
	public ResponseEntity<FileListJson> recursiveFileList() {
		List<FileMeta> metaList = fs.listDirectoryRecursive();
		return ResponseEntity.ok(new FileListJson(metaList, metaList.size()));
	}

	@GetMapping("/files/refresh")
	public ResponseEntity<FileListJson> fetchFilesFromFileSystem() {

		List<FileMeta> list = fs.refreshFileList();

		return ResponseEntity.ok(new FileListJson(list, list.size()));
	}

	@PostMapping(value = "/zip-stream", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE, produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
	public ResponseEntity<StreamingResponseBody> getZippedStream(FileRequest fileRequest, HttpServletRequest request,
			HttpServletResponse response) throws FileNotFoundException {

		log.debug("Zip stream request: {}", fileRequest);

		List<String> files = fileRequest.getFilecode();

		if (files.isEmpty()) {
			log.debug("Empty filecode list for Zip file download of multiple files");
			response.setStatus(204);
			return null;
		}

		Map<String, FileMeta> localFiles = fs.getLocalFiles();

		StreamingResponseBody stream = client -> zipStreamService.writeZip(client, files, localFiles);

		String filename = "custom_" + LocalDateTime.now().format(ZIP_FILENAME_FORMAT) + ".zip";

		HttpHeaders headers = new HttpHeaders();

		headers.set(HttpHeaders.ACCEPT_RANGES, "none");

		headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment;filename=" + filename);
		headers.set(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE);

		log.debug("Client " + request.getRemoteAddr() + " is trying to download: " + filename);

		return ResponseEntity.ok().headers(headers).body(stream);
	}

	@GetMapping("/zip-folder")
	@ConcurrencyLimit(4)
	public void downloadFolderZip(@RequestParam String path, HttpServletResponse response) throws IOException {

		Path folder = fs.getAppDir().resolve(path).normalize();

		if (!folder.startsWith(fs.getAppDir())) {
			response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid path");
			return;
		}
		if (!Files.isDirectory(folder)) {
			response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Not a folder");
			return;
		}

		response.setContentType("application/zip");
		response.setHeader("Content-Disposition", "attachment; filename=\"" + folder.getFileName() + ".zip\"");

		try (ZipOutputStream zos = new ZipOutputStream(response.getOutputStream());
				Stream<Path> walk = Files.walk(folder)) {

			walk.filter(Files::isRegularFile).forEach(file -> {
				// Zip entry names are always "/"-separated regardless of OS - a raw
				// Windows path would leak backslashes into the archive and break
				// cross-platform unzip tools.
				String entryName = folder.relativize(file).toString().replace("\\", "/");
				ZipEntry entry = new ZipEntry(entryName);
				try {
					zos.putNextEntry(entry);
					Files.copy(file, zos);
					zos.closeEntry();
				} catch (IOException e) {
					throw new UncheckedIOException(e);
				}
			});
		}
	}

	@PostMapping("/folder")
	public ResponseEntity<?> createFolder(@RequestParam String relativePath) {
		Path dir = fs.getAppDir().resolve(relativePath).normalize();
		if (!dir.startsWith(fs.getAppDir())) {
			return ResponseEntity.badRequest().body("Invalid path");
		}
		try {
			Files.createDirectories(dir);
		} catch (IOException e) {
			log.error("Failed to create folder {}", relativePath, e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to create folder");
		}
		fs.refreshFileList();
		broadcastFilesChanged();
		return ResponseEntity.ok().build();
	}

	@DeleteMapping("/folder")
	public ResponseEntity<?> deleteFolder(@RequestParam String path) {
		Path dir = fs.getAppDir().resolve(path).normalize();
		if (!dir.startsWith(fs.getAppDir()) || dir.equals(fs.getAppDir())) {
			return ResponseEntity.badRequest().body("Invalid path");
		}
		try {
			fs.moveToTrash(dir);
		} catch (IOException e) {
			log.error("Failed to delete folder {}", path, e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to delete folder");
		}
		fs.refreshFileList();
		broadcastFilesChanged();
		return ResponseEntity.ok().build();
	}

	@PutMapping("/folder/rename")
	public ResponseEntity<?> renameFolder(@RequestParam String path, @RequestParam String newRelativePath) {
		if (newRelativePath == null || newRelativePath.isBlank()) {
			return ResponseEntity.badRequest().body("newRelativePath is required");
		}
		Path dir = fs.getAppDir().resolve(path).normalize();
		if (!dir.startsWith(fs.getAppDir()) || dir.equals(fs.getAppDir())) {
			return ResponseEntity.badRequest().body("Invalid path");
		}
		try {
			fs.move(dir, newRelativePath);
		} catch (IllegalArgumentException e) {
			return ResponseEntity.badRequest().body(e.getMessage());
		} catch (FileAlreadyExistsException e) {
			return ResponseEntity.status(HttpStatus.CONFLICT).body("Something with that name already exists");
		} catch (IOException e) {
			log.error("Failed to rename folder {}", path, e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to rename folder");
		}
		fs.refreshFileList();
		broadcastFilesChanged();
		return ResponseEntity.ok().build();
	}

	// TODO Add Zip Stream of Folder using filecode and generate filecode using
	// relative path from appDir

	// file upload endpoint - support both multiple and single file upload
	@PostMapping("/upload")
	public ResponseEntity<Map<String, Object>> uploadMultipleFiles(@RequestPart("file") List<MultipartFile> parts,
			HttpServletRequest request) {
		log.debug("File upload request arrived");

		List<String> uploaded = new ArrayList<>();
		List<String> failed = new ArrayList<>();

		for (MultipartFile file : parts) {
			String originalFilename = file.getOriginalFilename();
			if (originalFilename == null || originalFilename.contains("..") || originalFilename.contains("/")
					|| originalFilename.contains("\\") || originalFilename.contains("<")
					|| originalFilename.contains(">") || originalFilename.contains("\"")) {
				log.warn("Rejected upload with unsafe filename: {}", originalFilename);
				failed.add(originalFilename);
				continue;
			}
			try {
				Path newFile = fs.getAppDir().resolve(originalFilename);
				try (InputStream in = file.getInputStream()) {
					Files.copy(in, newFile, StandardCopyOption.REPLACE_EXISTING);
				}
				transferHistoryService.logTransfer("MANUAL_UPLOAD", originalFilename, request.getRemoteAddr(), file.getSize());
				uploaded.add(originalFilename);
			} catch (Exception e) {
				log.error("Failed to upload file: {}", originalFilename, e);
				failed.add(originalFilename);
			}
		}

		if (!uploaded.isEmpty()) {
			broadcastFilesChanged();
		}

		Map<String, Object> body = Map.of("uploaded", uploaded, "failed", failed);
		return failed.isEmpty() ? ResponseEntity.ok(body) : ResponseEntity.status(HttpStatus.MULTI_STATUS).body(body);
	}

	@PostMapping("/upload/chunk")
	public ResponseEntity<?> uploadChunk(
			@RequestParam("file") MultipartFile file,
			@RequestParam("filename") String filename,
			@RequestParam("relativePath") String relativePath,
			@RequestParam("chunkIndex") int chunkIndex,
			@RequestParam("totalChunks") int totalChunks,
			@RequestParam("uuid") String uuid,
			HttpServletRequest request) {

		if (uuid == null || uuid.isBlank() || uuid.contains("..") || uuid.contains("/") || uuid.contains("\\")) {
			return ResponseEntity.badRequest().body("Invalid uuid");
		}

		// Refresh this upload's reservation TTL - a reservation that stops
		// seeing chunks (closed tab, dropped connection) is otherwise never
		// released and leaks reserved storage quota until restart.
		storageService.touch(uuid);

		try {
			// Resolve target directory
			Path targetDir = fs.getAppDir().resolve(relativePath).normalize();
			if (!targetDir.startsWith(fs.getAppDir())) {
				return ResponseEntity.badRequest().body("Invalid path");
			}
			if (filename.contains("..") || filename.contains("/") || filename.contains("\\")
					|| filename.contains("<") || filename.contains(">") || filename.contains("\"")) {
				return ResponseEntity.badRequest().body("Invalid filename");
			}
			Files.createDirectories(targetDir);

			// Stage chunks outside appDir, under data/uploads, so an in-flight upload's
			// partial chunks are never indexed/exposed via /files/recursive to the UI
			// or peer sync while the upload is incomplete.
			Path uploadsDir = fs.getData().resolve("uploads");
			Path tempDir = uploadsDir.resolve(uuid).normalize();
			if (!tempDir.startsWith(uploadsDir)) {
				return ResponseEntity.badRequest().body("Invalid uuid");
			}
			Files.createDirectories(tempDir);
			Path chunkFile = tempDir.resolve(String.valueOf(chunkIndex));

			// Save chunk (overwrite if exists, enabling resuming)
			Files.copy(file.getInputStream(), chunkFile, StandardCopyOption.REPLACE_EXISTING);

			// Check if all chunks are received
			boolean allChunksPresent = true;
			for (int i = 0; i < totalChunks; i++) {
				if (!Files.exists(tempDir.resolve(String.valueOf(i)))) {
					allChunksPresent = false;
					break;
				}
			}

			if (allChunksPresent) {
				try {
					// Synchronize on the unique file UUID to prevent concurrent merges
					synchronized (uuid.intern()) {
						Path targetFile = targetDir.resolve(filename);
						if (Files.exists(targetFile)) {
							if (Files.exists(tempDir)) {
								// A genuine pre-existing file, not a race with our own
								// merge (which deletes tempDir once it's done) - this
								// used to silently no-op here while still reporting
								// "Upload complete" to the client.
								return ResponseEntity.status(HttpStatus.CONFLICT)
										.body(Map.of("message", "A file named \"" + filename + "\" already exists",
												"completed", false));
							}
							// else: tempDir is already gone, meaning a concurrent duplicate
							// final-chunk request already completed this same merge - fall
							// through and report success, since the upload did complete.
						} else if (Files.exists(tempDir)) {
							try (OutputStream out = Files.newOutputStream(targetFile, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
								for (int i = 0; i < totalChunks; i++) {
									Path cFile = tempDir.resolve(String.valueOf(i));
									Files.copy(cFile, out);
								}
							}
							// Clean up temp directory
							try {
								for (int i = 0; i < totalChunks; i++) {
									Files.deleteIfExists(tempDir.resolve(String.valueOf(i)));
								}
								Files.deleteIfExists(tempDir);
							} catch (Exception ignored) {}
						}
					}
				} finally {
					// The upload for this uuid is done one way or another once all chunks
					// are in and a merge was attempted - release its reservation even if
					// the merge above failed, instead of leaking it until restart.
					storageService.releaseSpace(uuid);
				}
				log.info("Upload completed for file: {}", filename);
				try {
					long size = Files.size(targetDir.resolve(filename));
					transferHistoryService.logTransfer("MANUAL_UPLOAD", filename, request.getRemoteAddr(), size);
				} catch (Exception e) {}
				broadcastFilesChanged();
				return ResponseEntity.ok().body(Map.of("message", "Upload complete", "completed", true));
			}

			int percentage = (int) (((double) (chunkIndex + 1) / totalChunks) * 100);
			log.info("Upload in progress for file: {} - {}%", filename, percentage);
			return ResponseEntity.ok().body(Map.of("message", "Chunk received", "completed", false));
		} catch (IOException e) {
			log.error("Error uploading chunk", e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Error uploading chunk");
		}
	}

	@DeleteMapping("/files")
	public ResponseEntity<?> deleteFile(@RequestParam String filecode) {
		FileMeta fm = lookupFile(filecode);
		Path path = fm.getPath();
		if (!path.normalize().startsWith(fs.getAppDir())) {
			return ResponseEntity.badRequest().body("Invalid path");
		}
		try {
			fs.moveToTrash(path);
		} catch (IOException e) {
			log.error("Failed to delete {}", fm.getName(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to delete");
		}
		fs.getLocalFiles().remove(filecode);
		broadcastFilesChanged();
		return ResponseEntity.ok().build();
	}

	@PutMapping("/files/rename")
	public ResponseEntity<?> renameFile(@RequestParam String filecode, @RequestParam String newRelativePath) {
		if (newRelativePath == null || newRelativePath.isBlank()) {
			return ResponseEntity.badRequest().body("newRelativePath is required");
		}
		FileMeta fm = lookupFile(filecode);
		Path path = fm.getPath();
		if (!path.normalize().startsWith(fs.getAppDir())) {
			return ResponseEntity.badRequest().body("Invalid path");
		}
		try {
			fs.move(path, newRelativePath);
		} catch (IllegalArgumentException e) {
			return ResponseEntity.badRequest().body(e.getMessage());
		} catch (FileAlreadyExistsException e) {
			return ResponseEntity.status(HttpStatus.CONFLICT).body("Something with that name already exists");
		} catch (IOException e) {
			log.error("Failed to rename {}", fm.getName(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to rename");
		}
		fs.getLocalFiles().remove(filecode);
		broadcastFilesChanged();
		return ResponseEntity.ok().build();
	}

	/** Moves every selected file/folder to the trash in one request. */
	@PostMapping("/files/bulk-delete")
	public ResponseEntity<Map<String, Object>> bulkDelete(@RequestBody BulkFileRequest req) {
		return applyToEach(req.filecodes(), path -> fs.moveToTrash(path));
	}

	/**
	 * Moves every selected file/folder into one destination folder, keeping
	 * names. Never overwrites: a name clash at the destination fails that item.
	 */
	@PostMapping("/files/bulk-move")
	public ResponseEntity<Map<String, Object>> bulkMove(@RequestBody BulkFileRequest req) {
		String destination = req.destination() == null ? "" : req.destination();
		Path destDir = fs.getAppDir().resolve(destination).normalize();
		if (!destDir.startsWith(fs.getAppDir()) || !Files.isDirectory(destDir)) {
			return ResponseEntity.badRequest().body(Map.of("message", "Invalid destination folder"));
		}
		return applyToEach(req.filecodes(),
				path -> fs.move(path, fs.getAppDir().relativize(destDir.resolve(path.getFileName())).toString()));
	}

	private interface PathAction {
		void apply(Path path) throws IOException;
	}

	/**
	 * Runs action on each filecode's path, collecting per-item results instead
	 * of stopping at the first failure. Same filecode boundary and appDir
	 * containment as the single-item endpoints; 207 if anything failed.
	 */
	private ResponseEntity<Map<String, Object>> applyToEach(List<String> filecodes, PathAction action) {
		if (filecodes == null || filecodes.isEmpty()) {
			return ResponseEntity.badRequest().body(Map.of("message", "No items selected"));
		}
		List<String> done = new ArrayList<>();
		List<Map<String, String>> failed = new ArrayList<>();
		for (String code : filecodes) {
			FileMeta fm = code == null ? null : fs.getLocalFiles().get(code);
			if (fm == null || fm.getPath() == null || !Files.exists(fm.getPath())) {
				failed.add(Map.of("name", "Unknown item", "reason", "not found - refresh and try again"));
				continue;
			}
			Path path = fm.getPath().normalize();
			if (!path.startsWith(fs.getAppDir()) || path.equals(fs.getAppDir())) {
				failed.add(Map.of("name", fm.getName(), "reason", "invalid path"));
				continue;
			}
			try {
				action.apply(path);
				done.add(fm.getName());
			} catch (FileAlreadyExistsException e) {
				failed.add(Map.of("name", fm.getName(), "reason", "already exists there"));
			} catch (IllegalArgumentException e) {
				failed.add(Map.of("name", fm.getName(), "reason", e.getMessage()));
			} catch (IOException e) {
				log.error("Bulk operation failed for {}", fm.getName(), e);
				failed.add(Map.of("name", fm.getName(), "reason", "could not be changed"));
			}
		}
		if (!done.isEmpty()) {
			fs.refreshFileList();
			broadcastFilesChanged();
		}
		Map<String, Object> body = Map.of("done", done, "failed", failed);
		return failed.isEmpty() ? ResponseEntity.ok(body) : ResponseEntity.status(HttpStatus.MULTI_STATUS).body(body);
	}

	@GetMapping("/thumbnail")
	public ResponseEntity<Resource> thumbnail(@RequestParam String filecode, ServletWebRequest request) {
		FileMeta fm = lookupFile(filecode);
		if (fm.isDirectory())
			return ResponseEntity.badRequest().build();

		Path thumb;
		try {
			thumb = thumbnailService.getOrCreateThumbnail(fm);
		} catch (IOException e) {
			log.error("Failed to generate thumbnail for {}", fm.getName(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
		}
		if (thumb == null)
			return ResponseEntity.notFound().build();

		String eTag = generateETag(fm);
		if (request.checkNotModified(eTag, fm.getLastModifiedEpoch()))
			return null;

		MediaType mime = MediaTypeFactory.getMediaType(thumb.getFileName().toString())
				.orElse(MediaType.IMAGE_JPEG);
		return ResponseEntity.ok().eTag(eTag).lastModified(fm.getLastModifiedEpoch()).contentType(mime)
				.header(HttpHeaders.CACHE_CONTROL, "max-age=3600")
				.body(new FileSystemResource(thumb));
	}

	/**
	 * Info panel data for a live file/folder (filecode) or a trash item
	 * (trashcode). Checksums read the whole file, so they're opt-in.
	 */
	@GetMapping("/metadata")
	public Map<String, Map<String, String>> metadata(@RequestParam(required = false) String filecode,
			@RequestParam(required = false) String trashcode,
			@RequestParam(defaultValue = "false") boolean checksums) throws IOException {
		FileMeta fm = trashcode != null ? lookupTrashFile(trashcode) : lookupFile(filecode);
		return metadataService.describe(fm.getPath(), checksums);
	}

	@GetMapping("/trash/preview")
	public ResponseEntity<Resource> previewTrash(@RequestParam String trashcode) {
		FileMeta fm = lookupTrashFile(trashcode);
		if (fm.isDirectory())
			return ResponseEntity.badRequest().build();

		MediaType mime = MediaTypeFactory.getMediaType(fm.getName()).orElse(MediaType.APPLICATION_OCTET_STREAM);
		// Inline, not attachment - this is for the preview modal, not a download.
		ContentDisposition contentDisposition = ContentDisposition.inline().filename(fm.getName()).build();
		return ResponseEntity.ok().contentType(mime)
				.header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString())
				.body(new FileSystemResource(fm.getPath()));
	}

	@PutMapping("/trash/restore")
	public ResponseEntity<?> restoreFromTrash(@RequestParam String trashcode,
			@RequestParam(defaultValue = "false") boolean flatten) {
		FileMeta fm = lookupTrashFile(trashcode);
		try {
			fs.restoreFromTrash(fm.getPath(), flatten);
		} catch (IOException e) {
			log.error("Failed to restore {}", fm.getName(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to restore");
		}
		fs.getTrashFiles().remove(trashcode);
		fs.refreshFileList();
		broadcastFilesChanged();
		return ResponseEntity.ok().build();
	}

	@DeleteMapping("/trash")
	public ResponseEntity<?> deleteFromTrashPermanently(@RequestParam String trashcode) {
		FileMeta fm = lookupTrashFile(trashcode);
		try {
			fs.deleteFromTrash(fm.getPath());
		} catch (IOException e) {
			log.error("Failed to permanently delete {}", fm.getName(), e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to delete");
		}
		fs.getTrashFiles().remove(trashcode);
		return ResponseEntity.ok().build();
	}

	@DeleteMapping("/trash/empty")
	public ResponseEntity<?> emptyTrash() {
		try {
			fs.emptyTrash();
		} catch (IOException e) {
			log.error("Failed to empty trash", e);
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to empty trash");
		}
		fs.getTrashFiles().clear();
		return ResponseEntity.ok().build();
	}

	private FileMeta lookupTrashFile(String trashcode) {
		if (trashcode == null || trashcode.isBlank())
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trashcode is required.");

		FileMeta fm = fs.getTrashFiles().get(trashcode);
		if (fm == null)
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Trash item not found.");

		if (fm.getPath() == null || !Files.exists(fm.getPath()))
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Physical file missing.");

		return fm;
	}

	private void broadcastFilesChanged() {
		messagingTemplate.convertAndSend("/topic/files", "changed");
	}

	/**
	 * Plain download: matches when there's no Range header. Zero-copy full-file
	 * transfer via Resource, with ETag/Last-Modified 304 caching handled by Spring.
	 */
	@GetMapping("/download")
	public ResponseEntity<Resource> download(@RequestParam(required = false) String filecode,
			ServletWebRequest request) {

		FileMeta fm = lookupFile(filecode);
		Path path = fm.getPath();

		String eTag = generateETag(fm);
		long lastModified = fm.getLastModifiedEpoch();

		if (request.checkNotModified(eTag, lastModified)) {
			return null;
		}

		MediaType mime = MediaTypeFactory.getMediaType(fm.getName()).orElse(MediaType.APPLICATION_OCTET_STREAM);
		ContentDisposition contentDisposition = ContentDisposition.attachment().filename(fm.getName()).build();

		transferHistoryService.logTransfer("MANUAL_DOWNLOAD", fm.getName(), request.getRequest().getRemoteAddr(), fm.getSizeInBytes());

		return ResponseEntity.ok().eTag(eTag).lastModified(lastModified).contentType(mime)
				.header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString())
				.header(HttpHeaders.ACCEPT_RANGES, "bytes")
				.body(new FileSystemResource(path));
	}

	/**
	 * Range download: matches whenever a Range header is sent. Backed by Spring's
	 * built-in ResourceRegion support (HttpRange.toResourceRegions), which handles
	 * single-range, multi-range (multipart/byteranges), and If-Range validation
	 * through the ResourceRegionHttpMessageConverter instead of hand-rolled
	 * FileChannel streaming.
	 */
	@GetMapping(value = "/download", headers = HttpHeaders.RANGE)
	public ResponseEntity<List<ResourceRegion>> downloadRange(@RequestParam(required = false) String filecode,
			@RequestHeader(HttpHeaders.RANGE) String rangeHeader,
			@RequestHeader(value = HttpHeaders.IF_RANGE, required = false) String ifRangeHeader,
			HttpServletRequest request) {

		FileMeta fm = lookupFile(filecode);
		Path path = fm.getPath();
		long fileSize = fm.getSizeInBytes();

		String eTag = generateETag(fm);
		MediaType mime = MediaTypeFactory.getMediaType(fm.getName()).orElse(MediaType.APPLICATION_OCTET_STREAM);
		ContentDisposition contentDisposition = ContentDisposition.attachment().filename(fm.getName()).build();
		Resource resource = new FileSystemResource(path);

		boolean honorRange = ifRangeHeader == null || ifRangeHeader.equals(eTag);

		List<ResourceRegion> regions;
		HttpStatus status;
		try {
			if (honorRange) {
				List<HttpRange> ranges = HttpRange.parseRanges(rangeHeader);
				regions = HttpRange.toResourceRegions(ranges, resource);
				status = HttpStatus.PARTIAL_CONTENT;
			} else {
				// If-Range didn't match the current ETag: send the whole file instead.
				regions = List.of(new ResourceRegion(resource, 0, fileSize));
				status = HttpStatus.OK;
			}
		} catch (IllegalArgumentException e) {
			// A malformed or unsatisfiable Range header - 416, not a generic 500.
			return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
					.header(HttpHeaders.CONTENT_RANGE, "bytes */" + fileSize)
					.build();
		}

		long bytesServed = regions.stream().mapToLong(ResourceRegion::getCount).sum();
		transferHistoryService.logTransfer("MANUAL_DOWNLOAD", fm.getName(), request.getRemoteAddr(), bytesServed);

		return ResponseEntity.status(status).eTag(eTag).contentType(mime)
				.header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString())
				.body(regions);
	}

	private FileMeta lookupFile(String filecode) {
		if (filecode == null || filecode.isBlank())
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Filecode is required.");

		FileMeta fm = fs.getLocalFiles().get(filecode);
		if (fm == null)
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "File metadata not found.");

		if (fm.getPath() == null || !Files.exists(fm.getPath()))
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Physical file missing.");

		return fm;
	}

	// Colon-free (Windows-safe) timestamp for zip filenames, instead of raw
	// LocalDateTime.now().toString() which contains colons.
	private static final DateTimeFormatter ZIP_FILENAME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

	private String generateETag(FileMeta fm) {
		return "\"" + fm.getSizeInBytes() + "-" + fm.getLastModifiedEpoch() + "\"";
	}

}
