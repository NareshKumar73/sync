package com.source.open.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import com.source.open.payload.Chat;
import com.source.open.util.ChatRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

@RestController
@RequestMapping("/api/chat")
@CrossOrigin("*")
@Validated
public class ChatController {

    @Autowired
    private ChatRepository chatRepository;

    // Bounded instead of findAll() so chat history doesn't grow into an
    // unbounded query as the LAN's history accumulates over months. Default
    // page/size give the same "most recent messages, chronological order"
    // behavior the chat modal already relied on.
    @GetMapping
    public ResponseEntity<List<Chat>> getAllChats(@RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "200") @Min(1) @Max(1000) int size) {
        List<Chat> recent = chatRepository.findAllByOrderByTimestampDesc(PageRequest.of(page, size)).getContent();
        Collections.reverse(recent);
        return ResponseEntity.ok(recent);
    }

    @PostMapping
    public ResponseEntity<Chat> addChat(@Valid @RequestBody Chat chat, HttpServletRequest request) {
        chat.setSenderIp(request.getRemoteAddr());
        if (chat.getTimestamp() == null) {
            chat.setTimestamp(LocalDateTime.now());
        }
        Chat saved = chatRepository.save(chat);
        return ResponseEntity.ok(saved);
    }

    @org.springframework.messaging.handler.annotation.MessageMapping("/chat.sendMessage")
    @org.springframework.messaging.handler.annotation.SendTo("/topic/public")
    public Chat sendMessage(@org.springframework.messaging.handler.annotation.Payload Chat chat, org.springframework.messaging.simp.SimpMessageHeaderAccessor headerAccessor) {
        java.util.Map<String, Object> sessionAttributes = headerAccessor.getSessionAttributes();
        if (sessionAttributes != null) {
            chat.setSenderIp((String) sessionAttributes.get(com.source.open.config.SenderIpHandshakeInterceptor.SENDER_IP_ATTRIBUTE));
        }
        if (chat.getTimestamp() == null) {
            chat.setTimestamp(LocalDateTime.now());
        }
        return chatRepository.save(chat);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteChat(@PathVariable Long id) {
        chatRepository.deleteById(id);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteAllChats() {
        chatRepository.deleteAll();
        return ResponseEntity.ok().build();
    }
}
