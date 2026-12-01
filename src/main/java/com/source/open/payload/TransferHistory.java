package com.source.open.payload;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// Getter/Setter instead of @Data - see Chat.java for why.
@Entity
@Getter
@Setter
@NoArgsConstructor
public class TransferHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Type of transfer: "MANUAL_UPLOAD", "MANUAL_DOWNLOAD", "SYNC_JOB"
    private String type;

    // Name of the file transferred
    private String filename;

    // IP address of the remote client or sync node
    private String ipAddress;

    // Size of the file in bytes
    private Long fileSize;

    // When the transfer occurred
    private LocalDateTime timestamp;

    public String getFormattedSize() {
        return com.source.open.util.ByteSizeFormatter.format(fileSize != null ? fileSize : 0);
    }
}
