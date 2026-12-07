package com.source.open.service;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
	void pathChecksRejectSiblingPrefixAndAbsolutePaths(@TempDir Path workDir) throws IOException {
		String originalUserDir = System.getProperty("user.dir");
		System.setProperty("user.dir", workDir.toString());
		try {
			FileService fs = new FileService();
			Path file = Files.writeString(fs.getAppDir().resolve("a.txt"), "a");

			// "shared-evil" starts with appDir's name as a string, so a String.startsWith
			// check would wrongly accept it; Path.startsWith compares whole segments.
			for (String p : List.of("../shared-evil/x.txt", workDir.resolve("abs-escaped.txt").toString())) {
				assertThatThrownBy(() -> fs.move(file, p)).as("move %s", p).isInstanceOf(IllegalArgumentException.class);
				assertThatThrownBy(() -> fs.listDirectory(p)).as("list %s", p).isInstanceOf(IllegalArgumentException.class);
			}
			assertThat(file).exists();
			assertThat(fs.getData().resolve("shared-evil")).doesNotExist();
			assertThat(workDir.resolve("abs-escaped.txt")).doesNotExist();
		} finally {
			System.setProperty("user.dir", originalUserDir);
		}
	}

	@Test
	void moveNeverOverwritesAndNeverNestsAFolderInItself(@TempDir Path workDir) throws IOException {
		String originalUserDir = System.getProperty("user.dir");
		System.setProperty("user.dir", workDir.toString());
		try {
			FileService fs = new FileService();
			Path a = Files.writeString(fs.getAppDir().resolve("a.txt"), "a");
			Path b = Files.writeString(fs.getAppDir().resolve("b.txt"), "b");
			Path dir = Files.createDirectories(fs.getAppDir().resolve("dir/inner"));

			// Used to be REPLACE_EXISTING: renaming a.txt to b.txt destroyed b.txt outright.
			assertThatThrownBy(() -> fs.move(a, "b.txt")).isInstanceOf(FileAlreadyExistsException.class);
			assertThat(a).hasContent("a");
			assertThat(b).hasContent("b");

			assertThatThrownBy(() -> fs.move(dir.getParent(), "dir/inner/dir")).isInstanceOf(IllegalArgumentException.class);
			assertThat(dir).isDirectory();

			fs.move(a, "dir/a.txt"); // a plain move still works
			assertThat(fs.getAppDir().resolve("dir/a.txt")).hasContent("a");
		} finally {
			System.setProperty("user.dir", originalUserDir);
		}
	}

	@Test
	void caseOnlyRenameTakesEffect(@TempDir Path workDir) throws IOException {
		String originalUserDir = System.getProperty("user.dir");
		System.setProperty("user.dir", workDir.toString());
		try {
			FileService fs = new FileService();
			Path file = Files.writeString(fs.getAppDir().resolve("a.txt"), "a");
			Path dir = Files.createDirectory(fs.getAppDir().resolve("photos"));
			Files.writeString(dir.resolve("pic.txt"), "p");

			fs.move(file, "A.txt");
			fs.move(dir, "Photos");

			// Compare the names the filesystem reports: Path.equals/exists ignore case on Windows.
			try (var list = Files.list(fs.getAppDir())) {
				assertThat(list.map(p -> p.getFileName().toString())).containsExactlyInAnyOrder("A.txt", "Photos");
			}
			assertThat(fs.getAppDir().resolve("Photos/pic.txt")).hasContent("p");
		} finally {
			System.setProperty("user.dir", originalUserDir);
		}
	}

	@Test
	void listTrashRejectsPathsOutsideTheTrash(@TempDir Path workDir) throws IOException {
		String originalUserDir = System.getProperty("user.dir");
		System.setProperty("user.dir", workDir.toString());
		try {
			FileService fs = new FileService();

			for (String p : List.of("../shared", "../.trash-evil", "../../", workDir.toString())) {
				assertThatThrownBy(() -> fs.listTrash(p)).as("listTrash %s", p).isInstanceOf(IllegalArgumentException.class);
			}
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
