package com.source.open.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.text.CharacterIterator;
import java.text.StringCharacterIterator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Base64.Encoder;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;

import com.source.open.dto.FileMeta;

import lombok.Getter;
import lombok.extern.log4j.Log4j2;

@Log4j2
@Getter
@Service
public class FileService {

	// Present Working Directory - The directory from where java -jar was called to
	// run the Application
	private final Path pwd;

	private final Path data;

	private final Path appDir;

	private final Encoder base64Encoder;

	// FILE CODE - FILE META. ConcurrentHashMap, not LinkedHashMap - this is
	// read/written by concurrent virtual request threads and the @Scheduled
	// sync job; insertion order is irrelevant here since callers that need
	// ordering (listDirectory/listDirectoryRecursive) sort a separate List.
	private final Map<String, FileMeta> localFiles;

	// Same filecode indirection as localFiles, but a separate map/keyspace for
	// trashed entries (listTrash) - trash items are looked up and acted on
	// (restore/permanent delete) independently of the live file browser.
	private final Map<String, FileMeta> trashFiles;

	public FileService() throws IOException {

		pwd = Path.of(System.getProperty("user.dir")).toAbsolutePath();

		data = createFolder(pwd.resolve("data"));

		appDir = createFolder(data.resolve("shared"));

		base64Encoder = Base64.getUrlEncoder().withoutPadding();

		localFiles = new ConcurrentHashMap<>();
		trashFiles = new ConcurrentHashMap<>();
	}

	public Path createFolder(Path p) throws IOException {
		// createDirectories (not createDirectory) - idempotent and race-safe
		// against a concurrent caller creating the same folder (e.g. several
		// thumbnail requests racing to create data/thumbnails on first use),
		// unlike an exists-check followed by a plain create.
		Files.createDirectories(p);
		return p;
	}

	public Path getTrashDir() throws IOException {
		return createFolder(data.resolve(".trash"));
	}

	/**
	 * Moves a file or folder (works for either - Files.move handles a whole
	 * directory tree in one call) under appDir into the trash instead of
	 * deleting it, so an accidental delete is recoverable.
	 */
	public void moveToTrash(Path source) throws IOException {
		Path dest = getTrashDir().resolve(appDir.relativize(source));
		Files.createDirectories(dest.getParent());
		if (Files.exists(dest))
			dest = dest.resolveSibling(dest.getFileName() + "." + System.currentTimeMillis());
		Files.move(source, dest, StandardCopyOption.REPLACE_EXISTING);
	}

	/**
	 * Lists one directory of the trash (top-level entries only, same convention
	 * as listDirectory) - relativePath is relative to the trash root, not appDir.
	 * A trashed folder is listed as a single entry (its whole subtree moved as
	 * one unit by moveToTrash); browsing into it recurses with the same path
	 * param, matching listDirectory's folder-navigation convention.
	 */
	public List<FileMeta> listTrash(String relativePath) {
		Path trashDir;
		try {
			trashDir = getTrashDir();
		} catch (IOException e) {
			throw new RuntimeException(e);
		}

		Path currentDir = (relativePath == null || relativePath.isBlank()) ? trashDir
				: trashDir.resolve(relativePath).normalize();

		if (!currentDir.startsWith(trashDir))
			throw new IllegalArgumentException("Invalid path");

		List<FileMeta> result = new ArrayList<>();

		try (Stream<Path> stream = Files.list(currentDir)) {
			stream.forEach(path -> {
				FileMeta fm = buildTrashMeta(path, trashDir);
				if (fm == null)
					return;
				String code = new String(base64Encoder.encode(getHashLength8(fm.getRelativePath())));
				fm.setCode(code);
				if (!fm.isDirectory())
					fm.setUrl("/trash/preview?trashcode=" + code);
				trashFiles.put(code, fm);
				result.add(fm);
			});
		} catch (IOException e) {
			throw new RuntimeException(e);
		}

		result.sort(
				Comparator.comparing(FileMeta::isDirectory).reversed().thenComparing(FileMeta::getLastModifiedEpoch));

		return result;
	}

	private FileMeta buildTrashMeta(Path path, Path trashDir) {
		BasicFileAttributes meta;
		try {
			meta = Files.readAttributes(path, BasicFileAttributes.class);
		} catch (IOException e) {
			log.warn("Skipping unreadable trash entry {}", path, e);
			return null;
		}
		long time = meta.lastModifiedTime().toMillis();
		boolean isDir = meta.isDirectory();

		FileMeta fm = new FileMeta();
		fm.setName(path.getFileName().toString());
		fm.setRelativePath(trashDir.relativize(path).toString().replace("\\", "/"));
		fm.setLastModifiedEpoch(time);
		fm.setLastModified(Instant.ofEpochMilli(time).toString());
		fm.setPath(path);
		fm.setDirectory(isDir);
		// Trash entries aren't served via the main /download URL - listTrash
		// fills in a /trash/preview URL for files once the trashcode is known.
		fm.setUrl("");

		String relativePath = fm.getRelativePath();
		int slash = relativePath.lastIndexOf('/');
		// Only items trashed directly from appDir's root have no parent folder
		// to lose - anything nested can have had its original parent deleted
		// separately (or deleted as part of a parent that was itself trashed).
		fm.setOriginalFolderMissing(slash >= 0 && !Files.isDirectory(appDir.resolve(relativePath.substring(0, slash))));

		if (isDir) {
			fm.setFileType("");
			fm.setSize("-");
		} else {
			long size = meta.size();
			fm.setSize(friendlyFileSize(size));
			fm.setSizeInBytes(size);
			MediaType mime = MediaTypeFactory.getMediaType(fm.getName()).orElse(MediaType.APPLICATION_OCTET_STREAM);
			fm.setFileType(mime.getSubtype());
		}
		return fm;
	}

	/**
	 * Moves a trashed file/folder back under appDir. By default restores to the
	 * same relative path it was trashed from, recreating any original parent
	 * folders that no longer exist. If flatten is true (only meaningful when
	 * the original parent is already gone - see FileMeta.originalFolderMissing),
	 * it's placed directly under appDir's root by its bare name instead. Either
	 * way, never overwrites a file that now legitimately exists at the
	 * destination - like moveToTrash's own collision handling, renames with a
	 * timestamp suffix instead.
	 */
	public void restoreFromTrash(Path source, boolean flatten) throws IOException {
		Path trashDir = getTrashDir();
		Path dest = flatten ? appDir.resolve(source.getFileName()) : appDir.resolve(trashDir.relativize(source));
		Files.createDirectories(dest.getParent());
		if (Files.exists(dest))
			dest = dest.resolveSibling(dest.getFileName() + "." + System.currentTimeMillis());
		Files.move(source, dest, StandardCopyOption.REPLACE_EXISTING);
	}

	/**
	 * Permanently deletes a file or whole folder tree from the trash. The walk
	 * is fully materialized into a list before any delete happens, so the
	 * directory stream is closed first - deleting while it's still open can
	 * hang/fail on Windows.
	 */
	public void deleteFromTrash(Path target) throws IOException {
		if (!Files.exists(target))
			return;
		List<Path> paths;
		try (Stream<Path> walk = Files.walk(target)) {
			paths = walk.sorted(Comparator.reverseOrder()).toList();
		}
		for (Path p : paths) {
			Files.delete(p);
		}
	}

	public void emptyTrash() throws IOException {
		Path trashDir = getTrashDir();
		List<Path> children;
		try (Stream<Path> list = Files.list(trashDir)) {
			children = list.toList();
		}
		for (Path child : children) {
			deleteFromTrash(child);
		}
	}

	/**
	 * Renames or moves a file or folder under appDir to newRelativePath, also
	 * under appDir. Never overwrites: an existing destination throws
	 * FileAlreadyExistsException (REPLACE_EXISTING here used to permanently
	 * destroy the other file on a rename/move clash, bypassing the trash).
	 */
	public Path move(Path source, String newRelativePath) throws IOException {
		Path dest = appDir.resolve(newRelativePath).normalize();
		if (!dest.startsWith(appDir))
			throw new IllegalArgumentException("Invalid destination path");
		if (dest.startsWith(source) && !dest.equals(source))
			throw new IllegalArgumentException("Can't move a folder into itself");
		Files.createDirectories(dest.getParent());
		if (isCaseOnlyRename(source, dest)) {
			// On a case-insensitive filesystem Files.move sees a.txt -> A.txt as
			// the same file and does nothing, so go through a temporary name.
			Path temp = source.resolveSibling(".rename-" + System.nanoTime());
			Files.move(source, temp);
			try {
				Files.move(temp, dest);
			} catch (IOException e) {
				Files.move(temp, source); // put it back rather than leave the temp name
				throw e;
			}
		} else {
			Files.move(source, dest);
		}
		return dest;
	}

	// Same folder and same entry on disk, differing only in letter case. All of
	// these matter: isSameFile alone is also true for a link pointing at source.
	private static boolean isCaseOnlyRename(Path source, Path dest) throws IOException {
		String from = source.getFileName().toString();
		String to = dest.getFileName().toString();
		return !from.equals(to) && from.equalsIgnoreCase(to) && source.getParent().equals(dest.getParent())
				&& Files.exists(dest) && Files.isSameFile(source, dest);
	}

	public String friendlyFileSize(long bytes) {
		long absB = bytes == Long.MIN_VALUE ? Long.MAX_VALUE : Math.abs(bytes);
		if (absB < 1024) {
			return bytes + " B";
		}
		long value = absB;
		CharacterIterator ci = new StringCharacterIterator("KMGTPE");
		for (int i = 40; i >= 0 && absB > 0xfffccccccccccccL >> i; i -= 10) {
			value >>= 10;
			ci.next();
		}
		value *= Long.signum(bytes);
		return "%.1f %ciB".formatted(value / 1024.0, ci.current());
	}

	public List<FileMeta> refreshFileList() {

		localFiles.clear();

		// Re-index the whole tree, not just the root - clearing localFiles then
		// only listing the root would otherwise permanently drop every subfolder
		// file's filecode until that subfolder is browsed again.
		return listDirectoryRecursive();
	}

	public List<FileMeta> listDirectory(String relativePath) {

		Path currentDir = (relativePath == null || relativePath.isBlank()) ? appDir
				: appDir.resolve(relativePath).normalize();

		if (!currentDir.startsWith(appDir))
			throw new IllegalArgumentException("Invalid path");

		List<FileMeta> result = new ArrayList<>();

		try (Stream<Path> stream = Files.list(currentDir)) {

			stream.forEach(path -> {
				FileMeta fm = buildFileMeta(path);
				if (fm == null) {
					return;
				}
				// Hash the full relative path, not just the filename - two files with the
				// same name in different folders would otherwise collide on the same
				// filecode (listDirectoryRecursive already hashes relativePath; this now
				// matches it).
				String urlSafeFilename = new String(base64Encoder.encode(getHashLength8(fm.getRelativePath())));
				localFiles.put(urlSafeFilename, fm);
				result.add(fm);
			});

		} catch (IOException e) {
			throw new RuntimeException(e);
		}

		// folders first
		// result.sort(Comparator.comparing(FileMeta::isDirectory).reversed().thenComparing(FileMeta::getName,
		// String.CASE_INSENSITIVE_ORDER));
		result.sort(
				Comparator.comparing(FileMeta::isDirectory).reversed().thenComparing(FileMeta::getLastModifiedEpoch));

		return result;
	}

	public List<FileMeta> listDirectoryRecursive() {
		List<FileMeta> result = new ArrayList<>();
		try (Stream<Path> stream = Files.walk(appDir)) {
			stream.filter(p -> !p.equals(appDir)).forEach(path -> {
				FileMeta fm = buildFileMeta(path);
				if (fm == null) {
					return;
				}
				String urlSafeFilename = new String(base64Encoder.encode(getHashLength8(fm.getRelativePath())));
				localFiles.put(urlSafeFilename, fm);
				result.add(fm);
			});
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		result.sort(
				Comparator.comparing(FileMeta::isDirectory).reversed().thenComparing(FileMeta::getLastModifiedEpoch));
		return result;
	}

	/**
	 * Builds a FileMeta from a Path's current filesystem attributes, or returns
	 * null if the entry can't be read (e.g. deleted/moved mid-listing) - shared
	 * by listDirectory and listDirectoryRecursive, which previously duplicated
	 * this whole block.
	 */
	private FileMeta buildFileMeta(Path path) {
		String name = path.getFileName().toString();

		BasicFileAttributes meta;
		try {
			meta = Files.readAttributes(path, BasicFileAttributes.class);
		} catch (IOException e) {
			log.warn("Skipping unreadable entry {}", path, e);
			return null;
		}
		long size = meta.size();
		long time = meta.lastModifiedTime().toMillis();
		boolean isDir = meta.isDirectory();

		FileMeta fm = new FileMeta();
		fm.setName(name);
		fm.setRelativePath(appDir.relativize(path).toString().replace("\\", "/"));
		fm.setLastModifiedEpoch(time);
		fm.setLastModified(Instant.ofEpochMilli(time).toString());
		fm.setPath(path);

		String urlSafeFilename = new String(base64Encoder.encode(getHashLength8(fm.getRelativePath())));
		// Folders need a code too (the Details panel looks them up by it); folder
		// download/delete/rename still go by relativePath, not this code.
		fm.setCode(urlSafeFilename);

		if (isDir) {
			fm.setDirectory(true);
			fm.setFileType("");
			// TODO Set Folder Zip Download URL
			fm.setUrl("");
			fm.setSize("-");
		} else {
			fm.setDirectory(false);
			String downloadLink = "/download?filecode=" + urlSafeFilename;
			fm.setUrl(downloadLink);
			fm.setSize(friendlyFileSize(size));
			fm.setSizeInBytes(size);
			MediaType mime = MediaTypeFactory.getMediaType(name).orElse(MediaType.APPLICATION_OCTET_STREAM);
			fm.setFileType(mime.getSubtype());
		}

		return fm;
	}

	public byte[] getHashLength8(String name) {
		byte[] hashBytes = getHash(name);
		byte[] shortHash = new byte[8]; // 8 bytes = 64 bits

		System.arraycopy(hashBytes, 0, shortHash, 0, shortHash.length);

		return shortHash;
	}

	public byte[] getHash(String name) {
		try {
			return MessageDigest.getInstance("SHA3-256").digest(name.getBytes(StandardCharsets.UTF_8));
		} catch (Exception e) {
			log.error(e);
		}

		return new byte[] {};
	}

}
