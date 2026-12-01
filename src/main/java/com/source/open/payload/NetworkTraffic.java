package com.source.open.payload;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// Getter/Setter instead of @Data - see Chat.java for why.
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "network_traffic", uniqueConstraints = @UniqueConstraint(columnNames = "ipAddress"))
public class NetworkTraffic {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String ipAddress;

    private Long bytesSent = 0L;

    private Long bytesReceived = 0L;

    private LocalDateTime lastActive;
}
