package com.source.open.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.source.open.dto.FileMeta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

class ZipStreamServiceTest {

	@Test
	void packsSelectedFoldersWithTheirContentsAlongsideFiles(@TempDir Path root) throws IOException {
		Path file = Files.writeString(root.resolve("a.txt"), "top");
		Path folder = Files.createDirectories(root.resolve("photos/2024")).getParent();
		Files.writeString(folder.resolve("2024/pic.txt"), "pic");
		Files.createDirectory(folder.resolve("empty"));
		Path sameName = Files.writeString(Files.createDirectory(root.resolve("other")).resolve("photos"), "a file");

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		new ZipStreamService().writeZip(out, List.of("file", "folder", "clash"), Map.of(
				"file", FileMeta.builder().name("a.txt").path(file).build(),
				"folder", FileMeta.builder().name("photos").path(folder).directory(true).build(),
				"clash", FileMeta.builder().name("photos").path(sameName).build()));

		Map<String, String> entries = new LinkedHashMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) {
			for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
				entries.put(e.getName(), new String(zip.readAllBytes()));
			}
		}

		assertThat(entries).containsOnly(entry("a.txt", "top"), entry("photos/", ""), entry("photos/2024/", ""),
				entry("photos/2024/pic.txt", "pic"), entry("photos/empty/", ""), entry("photos (1)", "a file"));
	}
}
