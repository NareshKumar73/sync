package com.source.open.service;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.stereotype.Component;

import com.source.open.dto.FileMeta;

import lombok.extern.log4j.Log4j2;

/**
 * Writes the /zip-stream and /zip-folder archives. Split out of FileController so
 * 
 * @ConcurrencyLimit can actually cap concurrent zip writes: the controller
 *                   method only builds a StreamingResponseBody, which
 *                   Spring/Tomcat invokes later outside that method's own call
 *                   stack, so the limit has to sit on the method that does the
 *                   real work instead.
 */
@Log4j2
@Component
public class ZipStreamService {

	@ConcurrencyLimit(4)
	public void writeZip(OutputStream out, List<String> filecodes, Map<String, FileMeta> localFiles) {
		Set<String> usedEntryNames = new HashSet<>();
		try (ZipOutputStream zipOut = new ZipOutputStream(out)) {
			for (String filecode : filecodes) {
				FileMeta fm = localFiles.get(filecode);
				if (fm == null || fm.getPath() == null || !Files.exists(fm.getPath())) {
					continue;
				}
				String name = uniqueZipEntryName(usedEntryNames, fm.getName());
				if (fm.isDirectory()) {
					addFolder(zipOut, fm.getPath(), name + "/");
				} else {
					zipOut.putNextEntry(new ZipEntry(name));
					Files.copy(fm.getPath(), zipOut);
				}
			}
		} catch (Exception e) {
			log.error("Failed to build zip stream", e);
		}
	}

	/**
	 * Adds everything under folder, empty subfolders included. prefix is "" to put
	 * the contents at the top of the archive, or "name/" to nest them.
	 */
	public void addFolder(ZipOutputStream zipOut, Path folder, String prefix) throws IOException {
		try (Stream<Path> walk = Files.walk(folder)) {
			for (Path path : (Iterable<Path>) walk::iterator) {
				// Always "/"-separated: Windows separators break unzip tools elsewhere.
				String entry = prefix + folder.relativize(path).toString().replace("\\", "/");
				if (Files.isRegularFile(path)) {
					zipOut.putNextEntry(new ZipEntry(entry));
					Files.copy(path, zipOut);
				} else if (Files.isDirectory(path) && !entry.isEmpty()) {
					zipOut.putNextEntry(new ZipEntry(entry.endsWith("/") ? entry : entry + "/"));
				}
			}
		}
	}

	/**
	 * Disambiguates zip entry names - two selected files from different folders can
	 * share the same filename, which would otherwise abort the whole zip with a
	 * ZipException: duplicate entry.
	 */
	private String uniqueZipEntryName(Set<String> usedNames, String name) {
		String candidate = name;
		int suffix = 1;
		while (!usedNames.add(candidate)) {
			int dot = name.lastIndexOf('.');
			candidate = dot > 0 ? name.substring(0, dot) + " (" + suffix + ")" + name.substring(dot)
					: name + " (" + suffix + ")";
			suffix++;
		}
		return candidate;
	}
}
