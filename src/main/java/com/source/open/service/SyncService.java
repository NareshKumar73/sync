package com.source.open.service;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.source.open.dto.FileListJson;
import com.source.open.dto.FileMeta;
import com.source.open.entity.InstanceNode;
import com.source.open.dto.SyncConflict;
import com.source.open.repository.InstanceNodeRepository;
import com.source.open.util.PeerClient;

import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;

@Log4j2
@Service
@RequiredArgsConstructor
public class SyncService {

    private final FileService fs;
    private final InstanceNodeRepository nodeRepository;
    private final TransferHistoryService transferHistoryService;
    private final SimpMessagingTemplate messagingTemplate;
    private final RestClient restClient;
    private final PeerFileListClient peerFileListClient;

    // Self-reference through the Spring proxy, not "this" - needed so
    // autoSync() calling triggerSync() still goes through the @ConcurrencyLimit
    // advice below (AOP doesn't intercept same-instance self-invocation).
    @Autowired
    @Lazy
    private SyncService self;

    // Separate, much longer read timeout than the shared `restClient` field's
    // 2s (fine for a ping, too aggressive for streaming a large file over a
    // momentarily slow LAN link) - used only for the actual file transfer in
    // downloadFile().
    @Autowired
    @Qualifier("peerFileTransferRestClient")
    private RestClient fileTransferRestClient;

    private boolean isAutoSyncEnabled = false;

    // A map to store conflicts: key is file relative path, value is the remote
    // FileMeta plus which peer it came from (needed by the frontend to call
    // resolveConflict without guessing a baseUrl).
    private final ConcurrentHashMap<String, SyncConflict> syncConflicts = new ConcurrentHashMap<>();

    @Scheduled(fixedDelay = 10, timeUnit = TimeUnit.SECONDS)
    public void monitorNodeStatuses() {
        List<InstanceNode> nodes = nodeRepository.findAll();
        for (InstanceNode node : nodes) {
            boolean isWorking = PeerClient.isReachable(restClient, node.getIpAddress(), node.getPort());
            if (node.getIsWorking() == null || node.getIsWorking() != isWorking) {
                node.setIsWorking(isWorking);
                if (isWorking) {
                    node.setLastActive(LocalDateTime.now());
                }
                nodeRepository.save(node);
                log.info("Node {}:{} changed status to {}", node.getIpAddress(), node.getPort(), isWorking ? "ONLINE" : "OFFLINE");
                messagingTemplate.convertAndSend("/topic/nodes", "changed");
            }
        }
    }

    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    public void autoSync() {
        if (!isAutoSyncEnabled)
            return;
        log.info("Starting scheduled auto-sync...");
        self.triggerSync();
    }

    public void setAutoSync(boolean enabled) {
        this.isAutoSyncEnabled = enabled;
    }

    public boolean isAutoSyncEnabled() {
        return this.isAutoSyncEnabled;
    }

    @ConcurrencyLimit(1)
    public void triggerSync() {
        try {
            List<InstanceNode> nodes = nodeRepository.findAll();
            List<FileMeta> localFiles = fs.listDirectoryRecursive();

            // Use relative path + name as key for local files to easily find matches
            Map<String, FileMeta> localFilesMap = localFiles.stream()
                    .collect(Collectors.toMap(f -> f.getRelativePath(), f -> f));

            for (InstanceNode node : nodes) {
                try {
                    String baseUrl = "http://" + node.getIpAddress() + ":" + node.getPort();

                    // test connection
                    if (!PeerClient.isReachable(restClient, node.getIpAddress(), node.getPort())) {
                        node.setIsWorking(false);
                        nodeRepository.save(node);
                        continue;
                    }

                    node.setIsWorking(true);
                    node.setLastActive(LocalDateTime.now());
                    nodeRepository.save(node);

                    FileListJson remoteFiles = peerFileListClient.fetchRecursiveFiles(baseUrl);

                    if (remoteFiles != null && remoteFiles.files() != null) {
                        processRemoteFiles(baseUrl, remoteFiles.files(), localFilesMap);
                    }

                } catch (Exception e) {
                    log.warn("Failed to sync with node {}:{}", node.getIpAddress(), node.getPort());
                    node.setIsWorking(false);
                    nodeRepository.save(node);
                }
            }
            messagingTemplate.convertAndSend("/topic/files", "changed");
            messagingTemplate.convertAndSend("/topic/nodes", "changed");
        } finally {
            cleanTempDir();
        }
    }

    void processRemoteFiles(String baseUrl, List<FileMeta> remoteFiles, Map<String, FileMeta> localFilesMap) {
        for (FileMeta remote : remoteFiles) {
            String relativePath = remote.getRelativePath();

            if (remote.isDirectory()) {
                Path dirPath = fs.getAppDir().resolve(relativePath).normalize();
                if (!dirPath.startsWith(fs.getAppDir())) {
                    log.warn("Rejected remote directory outside shared folder: {}", relativePath);
                    continue;
                }
                if (!Files.exists(dirPath)) {
                    try {
                        Files.createDirectories(dirPath);
                    } catch (Exception e) {
                        log.error("Failed to create directory: " + relativePath);
                    }
                }
                continue;
            }

            FileMeta local = localFilesMap.get(relativePath);

            if (local == null) {
                // We don't have it, download it
                downloadFile(baseUrl, remote);
            } else {
                // We have it, check size and modified date with 2-second tolerance for FS precision loss
                long timeDiff = remote.getLastModifiedEpoch() - local.getLastModifiedEpoch();
                if (local.getSizeInBytes() != remote.getSizeInBytes() || timeDiff > 2000) {
                    // Conflict found. Do not overwrite. Add to conflicts.
                    syncConflicts.put(relativePath, new SyncConflict(remote, baseUrl));
                    log.info("Conflict found for file: {}. Ignoring remote file.", relativePath);
                }
            }
        }
    }

    private boolean downloadFile(String baseUrl, FileMeta remote) {
        String downloadUrl = baseUrl + remote.getUrl();
        Path dest = fs.getAppDir().resolve(remote.getRelativePath()).normalize();
        if (!dest.startsWith(fs.getAppDir())) {
            log.warn("Rejected sync download with path outside shared folder: {}", remote.getRelativePath());
            return false;
        }
        Path tempDir = fs.getData().resolve("temp");
        Path tempFile = tempDir.resolve(remote.getRelativePath() + ".part");

        try {
            // Ensure parent directory exists for both dest and tempFile
            Files.createDirectories(dest.getParent());
            Files.createDirectories(tempFile.getParent());

            long existingLength = 0;
            if (Files.exists(tempFile)) {
                existingLength = Files.size(tempFile);
                if (existingLength >= remote.getSizeInBytes()) {
                    Files.delete(tempFile);
                    existingLength = 0;
                }
            }

            final long startByte = existingLength;
            var requestHeadersSpec = fileTransferRestClient.get().uri(downloadUrl);
            if (startByte > 0) {
                requestHeadersSpec.header("Range", "bytes=" + startByte + "-");
            }

            Boolean success = requestHeadersSpec.exchange((request, response) -> {
                int status = response.getStatusCode().value();
                if (status == 200 || status == 206) {
                    boolean append = (status == 206 && startByte > 0);
                    try (InputStream is = response.getBody();
                         OutputStream os = Files.newOutputStream(tempFile,
                             StandardOpenOption.CREATE,
                             append ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING,
                             StandardOpenOption.WRITE)) {
                        is.transferTo(os);
                    }

                    long finalSize = Files.size(tempFile);
                    if (finalSize == remote.getSizeInBytes()) {
                        try {
                            Files.move(tempFile, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                            Files.move(tempFile, dest, StandardCopyOption.REPLACE_EXISTING);
                        }

                        try {
                            Files.setLastModifiedTime(dest, java.nio.file.attribute.FileTime.fromMillis(remote.getLastModifiedEpoch()));
                        } catch (Exception ex) {
                            log.error("Failed to set last modified time for " + dest, ex);
                        }

                        log.info("Downloaded missing file: " + remote.getRelativePath());

                        transferHistoryService.logTransfer("SYNC_JOB", remote.getRelativePath(), extractHost(baseUrl), remote.getSizeInBytes());
                        return true;
                    } else {
                        log.warn("Size mismatch for downloaded file {}: expected {} bytes, got {} bytes",
                            remote.getRelativePath(), remote.getSizeInBytes(), finalSize);
                        return false;
                    }
                } else {
                    log.error("Failed to download file " + remote.getRelativePath() + ", HTTP status: " + status);
                    if (status == 416) {
                        try {
                            Files.deleteIfExists(tempFile);
                        } catch (Exception ignored) {}
                    }
                    return false;
                }
            });
            return Boolean.TRUE.equals(success);
        } catch (Exception e) {
            log.error("Failed to download file " + remote.getRelativePath(), e);
            return false;
        }
    }

    private void cleanTempDir() {
        try {
            Path tempDir = fs.getData().resolve("temp");
            if (Files.exists(tempDir)) {
                try (Stream<Path> stream = Files.walk(tempDir)) {
                    List<Path> paths = stream.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
                    for (Path p : paths) {
                        if (Files.isDirectory(p)) {
                            try (Stream<Path> s = Files.list(p)) {
                                if (s.findAny().isEmpty()) {
                                    Files.delete(p);
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to clean empty temp directories", e);
        }
    }

    public Map<String, SyncConflict> getConflicts() {
        return syncConflicts;
    }

    public void resolveConflict(String relativePath, String baseUrl) {
        SyncConflict conflict = syncConflicts.get(relativePath);
        if (conflict == null) {
            return;
        }
        if (!isRegisteredNode(baseUrl)) {
            log.warn("Rejected sync resolve with unregistered baseUrl: {}", baseUrl);
            return;
        }
        // Only clear the conflict once the remote copy is actually down on disk -
        // downloadFile() used to fail silently (network error, size mismatch,
        // non-2xx status) while this still removed the conflict as if resolved,
        // permanently losing track of it.
        if (downloadFile(baseUrl, conflict.remote())) {
            syncConflicts.remove(relativePath);
        } else {
            log.warn("Conflict resolve download failed for {}, leaving conflict in place", relativePath);
        }
    }

    // URI.create(baseUrl).getHost() correctly handles an IPv6 literal host
    // (e.g. "http://[::1]:9005") - a plain
    // baseUrl.replace(...).split(":")[0] does not, since an IPv6 address
    // itself contains colons.
    private static String extractHost(String baseUrl) {
        try {
            return URI.create(baseUrl).getHost();
        } catch (Exception e) {
            return baseUrl;
        }
    }

    /**
     * baseUrl is client-supplied; without this check a caller could make this
     * server issue an outbound request to any URL and write the response to
     * disk (SSRF). Only allow URLs matching an IP:port already registered as
     * a peer node.
     */
    private boolean isRegisteredNode(String baseUrl) {
        try {
            URI uri = URI.create(baseUrl);
            String host = uri.getHost();
            int port = uri.getPort();
            if (host == null || port == -1) {
                return false;
            }
            return nodeRepository.findAll().stream()
                    .anyMatch(n -> host.equals(n.getIpAddress()) && n.getPort() != null && port == n.getPort());
        } catch (Exception e) {
            return false;
        }
    }
}
