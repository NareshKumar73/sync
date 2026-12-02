package com.source.open.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.source.open.entity.Clipboard;

@Repository
public interface ClipboardRepository extends JpaRepository<Clipboard, Long> {
}
