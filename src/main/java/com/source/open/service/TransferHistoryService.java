package com.source.open.service;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.source.open.entity.TransferHistory;
import com.source.open.repository.TransferHistoryRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;

/**
 * Previously duplicated between FileController (manual uploads/downloads)
 * and SyncService (sync downloads, which skipped the coalescing below
 * entirely - every synced file got its own row even within the same hour).
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class TransferHistoryService {

	private final TransferHistoryRepository transferHistoryRepo;

	public void logTransfer(String type, String filename, String ipAddress, long size) {
		try {
			Optional<TransferHistory> recentOpt = transferHistoryRepo
					.findFirstByIpAddressAndFilenameAndTypeOrderByTimestampDesc(ipAddress, filename, type);

			if (recentOpt.isPresent()) {
				TransferHistory recent = recentOpt.get();
				// If the transfer happened within the last 1 hour, accumulate size
				if (recent.getTimestamp().isAfter(LocalDateTime.now().minusHours(1))) {
					recent.setFileSize(recent.getFileSize() + size);
					recent.setTimestamp(LocalDateTime.now());
					transferHistoryRepo.save(recent);
					return;
				}
			}

			TransferHistory th = new TransferHistory();
			th.setType(type);
			th.setFilename(filename);
			th.setIpAddress(ipAddress);
			th.setFileSize(size);
			th.setTimestamp(LocalDateTime.now());
			transferHistoryRepo.save(th);
		} catch (Exception e) {
			log.error("Failed to log transfer history", e);
		}
	}
}
