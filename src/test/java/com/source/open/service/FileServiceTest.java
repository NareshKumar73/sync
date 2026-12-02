package com.source.open.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileServiceTest {

	@Test
	void listDirectoryRejectsPathEscapingAppDir(@TempDir Path workDir) throws IOException {
		String originalUserDir = System.getProperty("user.dir");
		System.setProperty("user.dir", workDir.toString());
		try {
			FileService fs = new FileService();
			assertThatThrownBy(() -> fs.listDirectory("../../outside")).isInstanceOf(IllegalArgumentException.class);
		} finally {
			System.setProperty("user.dir", originalUserDir);
		}
	}

	@Test
	void moveRejectsDestinationEscapingAppDir(@TempDir Path workDir) throws IOException {
		String originalUserDir = System.getProperty("user.dir");
		System.setProperty("user.dir", workDir.toString());
		try {
			FileService fs = new FileService();
			Path file = Files.writeString(fs.getAppDir().resolve("a.txt"), "a");

			assertThatThrownBy(() -> fs.move(file, "../../outside-" + System.nanoTime() + ".txt"))
					.isInstanceOf(IllegalArgumentException.class);
		} finally {
			System.setProperty("user.dir", originalUserDir);
		}
	}

	@Test
	void sameFilenameInDifferentFoldersGetsDifferentFilecodes(@TempDir Path workDir) throws IOException {
		String originalUserDir = System.getProperty("user.dir");
		System.setProperty("user.dir", workDir.toString());
		try {
			FileService fs = new FileService();
			Path a = Files.createDirectory(fs.getAppDir().resolve("a"));
			Path b = Files.createDirectory(fs.getAppDir().resolve("b"));
			Files.writeString(a.resolve("notes.txt"), "a");
			Files.writeString(b.resolve("notes.txt"), "b");

			String codeA = fs.listDirectory("a").get(0).getCode();
			String codeB = fs.listDirectory("b").get(0).getCode();

			assertThat(codeA).isNotEqualTo(codeB);
		} finally {
			System.setProperty("user.dir", originalUserDir);
		}
	}

	@Test
	void refreshFileListKeepsSubfolderFilesIndexed(@TempDir Path workDir) throws IOException {
		String originalUserDir = System.getProperty("user.dir");
		System.setProperty("user.dir", workDir.toString());
		try {
			FileService fs = new FileService();
			Path sub = Files.createDirectory(fs.getAppDir().resolve("sub"));
			Files.writeString(sub.resolve("deep.txt"), "x");
			fs.listDirectory("sub"); // index it once, as browsing into the folder would

			fs.refreshFileList();

			boolean stillIndexed = fs.getLocalFiles().values().stream()
					.anyMatch(fm -> "deep.txt".equals(fm.getName()));
			assertThat(stillIndexed).isTrue();
		} finally {
			System.setProperty("user.dir", originalUserDir);
		}
	}
}
