package com.source.open.payload;

import java.util.List;

public record FileListJson(List<FileMeta> files, int totalElements) {

	public FileListJson(List<FileMeta> files) {
		this(files, files.size());
	}

}
