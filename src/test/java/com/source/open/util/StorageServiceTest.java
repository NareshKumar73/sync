package com.source.open.util;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

import com.source.open.config.AppStorageProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StorageServiceTest {

	@Test
	void reserveSpaceRejectsNegativeSize(@TempDir Path appDir) {
		FileService fs = mock(FileService.class);
		when(fs.getAppDir()).thenReturn(appDir);
		StorageService storage = new StorageService(fs, new AppStorageProperties(DataSize.ofGigabytes(25)));

		// A negative size would otherwise pass the "currentUsed + reserved + size >
		// maxLimit" check for free and corrupt getReservedSpace()'s running total,
		// defeating the storage quota entirely.
		boolean accepted = storage.reserveSpace("test-uuid", -999_999_999L);

		assertThat(accepted).isFalse();
		assertThat(storage.getReservedSpace()).isZero();
	}
}
