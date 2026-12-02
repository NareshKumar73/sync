package com.source.open.service;

import com.source.open.config.AppStorageProperties;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

@Log4j2
@Service
public class StorageService {

    // A reservation that hasn't seen a chunk in this long is treated as
    // abandoned (browser closed, tab crashed, network dropped mid-upload -
    // none of which ever reach /api/storage/release) and evicted, instead of
    // leaking reserved quota until the server restarts. Not static/final so
    // tests can shrink it instead of waiting an hour for real eviction.
    private final long reservationTtlMs;

    private record Reservation(long bytes, long lastActivityAt) {
    }

    private final FileService fileService;
    private final ConcurrentHashMap<String, Reservation> activeUploads;
    private final long maxLimit;

    // Walking the whole shared folder is expensive and this is polled every few
    // seconds by the dashboard, so cache the result briefly instead of tracking
    // per-file deltas (which would need to stay in sync with uploads, sync
    // downloads, deletes, and files added directly on disk).
    private static final long USED_SPACE_CACHE_MS = 2000;
    private volatile long cachedUsedSpace;
    private volatile long cachedUsedSpaceAt;

    // Explicitly @Autowired - with the package-private test constructor below
    // also present, Spring can no longer infer which of the two to use for
    // injection on its own.
    @Autowired
    public StorageService(FileService fileService, AppStorageProperties storageProperties) {
        this(fileService, storageProperties, 60L * 60 * 1000);
    }

    StorageService(FileService fileService, AppStorageProperties storageProperties, long reservationTtlMs) {
        this.fileService = fileService;
        this.activeUploads = new ConcurrentHashMap<>();
        this.maxLimit = storageProperties.limit().toBytes();
        this.reservationTtlMs = reservationTtlMs;
    }

    public long getCurrentUsedSpace() {
        long now = System.currentTimeMillis();
        if (now - cachedUsedSpaceAt < USED_SPACE_CACHE_MS) {
            return cachedUsedSpace;
        }
        long size = 0;
        try (Stream<Path> stream = Files.walk(fileService.getAppDir())) {
            size = stream
                .filter(Files::isRegularFile)
                .mapToLong(p -> {
                    try {
                        return Files.size(p);
                    } catch (IOException e) {
                        return 0L; // vanished mid-walk - same as the old File.length() behavior
                    }
                })
                .sum();
        } catch (IOException e) {
            log.error("Failed to calculate folder size", e);
        }
        cachedUsedSpace = size;
        cachedUsedSpaceAt = now;
        return size;
    }

    public long getReservedSpace() {
        evictAbandonedReservations();
        return activeUploads.values().stream().mapToLong(Reservation::bytes).sum();
    }

    public synchronized boolean reserveSpace(String uuid, long expectedTotalSize) {
        if (expectedTotalSize < 0) {
            return false;
        }
        long currentUsed = getCurrentUsedSpace();
        long currentReserved = getReservedSpace();

        if (currentUsed + currentReserved + expectedTotalSize > maxLimit) {
            return false;
        }

        activeUploads.put(uuid, new Reservation(expectedTotalSize, System.currentTimeMillis()));
        return true;
    }

    public void releaseSpace(String uuid) {
        activeUploads.remove(uuid);
    }

    // Called once per chunk received for a given upload, so a reservation's
    // TTL keeps extending as long as chunks keep arriving - a large but
    // actively-progressing upload is never evicted mid-transfer, only one
    // that's gone silent.
    public void touch(String uuid) {
        activeUploads.computeIfPresent(uuid, (id, r) -> new Reservation(r.bytes(), System.currentTimeMillis()));
    }

    private void evictAbandonedReservations() {
        long cutoff = System.currentTimeMillis() - reservationTtlMs;
        activeUploads.values().removeIf(r -> r.lastActivityAt() < cutoff);
    }

    public Map<String, Object> getStorageStatus() {
        long currentUsed = getCurrentUsedSpace();
        long currentReserved = getReservedSpace();
        long remaining = maxLimit - (currentUsed + currentReserved);
        if (remaining < 0) remaining = 0;
        
        return Map.of(
            "limit", maxLimit,
            "used", currentUsed,
            "reserved", currentReserved,
            "remaining", remaining
        );
    }
}
