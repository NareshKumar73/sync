package com.source.open.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.*;
import com.source.open.entity.Clipboard;
import com.source.open.repository.ClipboardRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/clipboard")
@RequiredArgsConstructor
public class ClipboardController {

    private final ClipboardRepository clipboardRepository;

    private final SimpMessagingTemplate messagingTemplate;

    @GetMapping
    public ResponseEntity<List<Clipboard>> getAllClipboards() {
        return ResponseEntity.ok(clipboardRepository.findAll());
    }

    @PostMapping
    public ResponseEntity<Clipboard> addClipboard(@Valid @RequestBody Clipboard clipboard, HttpServletRequest request) {
        clipboard.setSenderIp(request.getRemoteAddr());
        clipboard.setTimestamp(LocalDateTime.now());
        Clipboard saved = clipboardRepository.save(clipboard);
        messagingTemplate.convertAndSend("/topic/clipboard", "changed");
        return ResponseEntity.ok(saved);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteClipboard(@PathVariable Long id) {
        clipboardRepository.deleteById(id);
        messagingTemplate.convertAndSend("/topic/clipboard", "changed");
        return ResponseEntity.ok().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteAllClipboards() {
        clipboardRepository.deleteAll();
        messagingTemplate.convertAndSend("/topic/clipboard", "changed");
        return ResponseEntity.ok().build();
    }
}
