package com.source.open.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.source.open.entity.TransferHistory;

@Repository
public interface TransferHistoryRepository extends JpaRepository<TransferHistory, Long> {
	Page<TransferHistory> findAllByOrderByTimestampDesc(Pageable pageable);

	Optional<TransferHistory> findFirstByIpAddressAndFilenameAndTypeOrderByTimestampDesc(String ipAddress,
			String filename, String type);
}
