package com.source.open.payload;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

// Getter/Setter instead of @Data: Lombok's @Data-generated equals()/hashCode()
// use every field, which breaks JPA entity identity semantics (an entity's
// apparent equality/hash would change once its generated @Id is assigned).
@Entity
@Table(name = "chat_messages")
@Getter
@Setter
@NoArgsConstructor
public class Chat {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Column(columnDefinition = "TEXT")
    private String message;

    private String senderIp;

    private String senderName;

    private String senderAvatar;

    private LocalDateTime timestamp;
}
