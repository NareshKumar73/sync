package com.source.open.service;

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

	@Test
	void abandonedReservationIsEvictedAfterTtlExpires(@TempDir Path appDir) throws InterruptedException {
		FileService fs = mock(FileService.class);
		when(fs.getAppDir()).thenReturn(appDir);
		// 1ms TTL instead of the real 1 hour - exercises the same eviction
		// logic without the test actually waiting an hour.
		StorageService storage = new StorageService(fs, new AppStorageProperties(DataSize.ofGigabytes(25)), 1);

		storage.reserveSpace("abandoned-uuid", 1000L);
		assertThat(storage.getReservedSpace()).isEqualTo(1000L);

		Thread.sleep(10);

		// Nothing ever released it (simulating a closed tab / dropped upload) -
		// getReservedSpace() should evict it as abandoned instead of leaking it.
		assertThat(storage.getReservedSpace()).isZero();
	}

	@Test
	void touchKeepsAnActiveUploadFromBeingEvicted(@TempDir Path appDir) throws InterruptedException {
		FileService fs = mock(FileService.class);
		when(fs.getAppDir()).thenReturn(appDir);
		StorageService storage = new StorageService(fs, new AppStorageProperties(DataSize.ofGigabytes(25)), 50);

		storage.reserveSpace("active-uuid", 1000L);
		Thread.sleep(30);
		storage.touch("active-uuid"); // simulates another chunk arriving
		Thread.sleep(30);

		// 60ms have passed since the reservation, longer than the 50ms TTL, but
		// touch() reset the clock 30ms ago - still well within the TTL.
		assertThat(storage.getReservedSpace()).isEqualTo(1000L);
	}
}
