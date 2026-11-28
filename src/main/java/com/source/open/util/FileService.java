package com.source.open.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.text.CharacterIterator;
import java.text.StringCharacterIterator;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Base64.Encoder;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;

import com.source.open.payload.FileMeta;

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

	// FILE CODE - FILE META
	private final LinkedHashMap<String, FileMeta> localFiles;

	public FileService() throws IOException {

		pwd = Path.of(System.getProperty("user.dir")).toAbsolutePath();

		data = createFolder(pwd.resolve("data"));

		appDir = createFolder(data.resolve("shared"));

		base64Encoder = Base64.getUrlEncoder().withoutPadding();

		localFiles = new LinkedHashMap<>();
	}

	public Path createFolder(Path p) throws IOException {
		if (!Files.exists(p))
			p = Files.createDirectory(p);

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
	 * Renames or moves a file or folder under appDir to newRelativePath, also
	 * under appDir.
	 */
	public Path move(Path source, String newRelativePath) throws IOException {
		Path dest = appDir.resolve(newRelativePath).normalize();
		if (!dest.startsWith(appDir))
			throw new IllegalArgumentException("Invalid destination path");
		Files.createDirectories(dest.getParent());
		Files.move(source, dest, StandardCopyOption.REPLACE_EXISTING);
		return dest;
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

				String name = path.getFileName().toString();

				BasicFileAttributes meta;
				try {
					meta = Files.readAttributes(path, BasicFileAttributes.class);
				} catch (IOException e) {
					// Skip it rather than indexing a bogus zero-size placeholder - the file
					// may have just been deleted/moved mid-listing.
					log.warn("Skipping unreadable entry {}", path, e);
					return;
				}
				long size = meta.size();
				long time = meta.lastModifiedTime().toMillis();
				boolean isDir = meta.isDirectory();

				FileMeta fm = new FileMeta();
				fm.setName(name);
				fm.setRelativePath(appDir.relativize(path).toString().replace("\\", "/"));
				fm.setLastModifiedEpoch(time);
				fm.setLastModified(new Date(time).toString());
				fm.setPath(path);

				// Hash the full relative path, not just the filename - two files with the
				// same name in different folders would otherwise collide on the same
				// filecode (listDirectoryRecursive already hashes relativePath; this now
				// matches it).
				String urlSafeFilename = new String(base64Encoder.encode(getHashLength8(fm.getRelativePath())));

				if (isDir) {
					fm.setDirectory(true);

					fm.setFileType("");
					// TODO Set Folder Zip Download URL
					fm.setUrl("");
					fm.setSize("-");
				} else {
					fm.setDirectory(false);

					String downloadLink = "/download?filecode=" + urlSafeFilename;

					fm.setCode(urlSafeFilename);
					fm.setUrl(downloadLink);

					fm.setSize(friendlyFileSize(size));
					fm.setSizeInBytes(size);

					MediaType mime = MediaTypeFactory.getMediaType(name).orElse(MediaType.APPLICATION_OCTET_STREAM);

					fm.setFileType(mime.getSubtype());
				}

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
				String name = path.getFileName().toString();
				BasicFileAttributes meta;
				try {
					meta = Files.readAttributes(path, BasicFileAttributes.class);
				} catch (IOException e) {
					log.warn("Skipping unreadable entry {}", path, e);
					return;
				}
				long size = meta.size();
				long time = meta.lastModifiedTime().toMillis();
				boolean isDir = meta.isDirectory();
				FileMeta fm = new FileMeta();
				fm.setName(name);
				fm.setRelativePath(appDir.relativize(path).toString().replace("\\", "/"));
				fm.setLastModifiedEpoch(time);
				fm.setLastModified(new Date(time).toString());
				fm.setPath(path);
				String urlSafeFilename = new String(base64Encoder.encode(getHashLength8(fm.getRelativePath())));
				if (isDir) {
					fm.setDirectory(true);
					fm.setFileType("");
					fm.setUrl("");
					fm.setSize("-");
				} else {
					fm.setDirectory(false);
					String downloadLink = "/download?filecode=" + urlSafeFilename;
					fm.setCode(urlSafeFilename);
					fm.setUrl(downloadLink);
					fm.setSize(friendlyFileSize(size));
					fm.setSizeInBytes(size);
					MediaType mime = MediaTypeFactory.getMediaType(name).orElse(MediaType.APPLICATION_OCTET_STREAM);
					fm.setFileType(mime.getSubtype());
				}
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
