package com.source.open.dto;

import java.nio.file.Path;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@NoArgsConstructor
@AllArgsConstructor
@Data
@Builder
public class FileMeta {

	private String url;

	private String name;
	private String code;

	private boolean directory;

	private String size;
	private long sizeInBytes;

	private String lastModified;
	private long lastModifiedEpoch;

	private String relativePath;

	@JsonIgnore
	private Path path;

	private String fileType;

	// Trash listings only: true when this item's original parent folder no
	// longer exists under appDir (e.g. the parent was itself deleted after
	// this item), so a restore needs to ask whether to recreate the folder
	// or flatten into the shared root. Always false for the main file browser.
	private boolean originalFolderMissing;
}
