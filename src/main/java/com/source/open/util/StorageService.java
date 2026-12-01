package com.source.open.util;

import com.source.open.config.AppStorageProperties;
import lombok.extern.log4j.Log4j2;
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

    private final FileService fileService;
    private final ConcurrentHashMap<String, Long> activeUploads;
    private final long maxLimit;

    // Walking the whole shared folder is expensive and this is polled every few
    // seconds by the dashboard, so cache the result briefly instead of tracking
    // per-file deltas (which would need to stay in sync with uploads, sync
    // downloads, deletes, and files added directly on disk).
    private static final long USED_SPACE_CACHE_MS = 2000;
    private volatile long cachedUsedSpace;
    private volatile long cachedUsedSpaceAt;

    public StorageService(FileService fileService, AppStorageProperties storageProperties) {
        this.fileService = fileService;
        this.activeUploads = new ConcurrentHashMap<>();
        this.maxLimit = storageProperties.limit().toBytes();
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
        return activeUploads.values().stream().mapToLong(Long::longValue).sum();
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
        
        activeUploads.put(uuid, expectedTotalSize);
        return true;
    }

    public void releaseSpace(String uuid) {
        activeUploads.remove(uuid);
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
