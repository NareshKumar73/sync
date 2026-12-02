package com.source.open.service;

import java.io.OutputStream;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.stereotype.Component;

import com.source.open.dto.FileMeta;

import lombok.extern.log4j.Log4j2;

/**
 * Writes the multi-file /zip-stream archive. Split out of FileController so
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
				if (fm == null || fm.isDirectory() || fm.getPath() == null || !Files.exists(fm.getPath())) {
					continue;
				}
				zipOut.putNextEntry(new ZipEntry(uniqueZipEntryName(usedEntryNames, fm.getName())));
				Files.copy(fm.getPath(), zipOut);
			}
		} catch (Exception e) {
			log.error("Failed to build zip stream", e);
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
