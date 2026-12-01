package com.source.open.payload;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

// Getter/Setter instead of @Data - see Chat.java for why.
// The (ipAddress, port) unique constraint closes a TOCTOU race in
// NetworkController.addNode(): two concurrent POSTs for the same peer could
// both pass the existing.isPresent() check before either save() commits.
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = { "ipAddress", "port" }))
@Getter
@Setter
@NoArgsConstructor
public class InstanceNode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    private String ipAddress;

    @NotNull
    @Min(1)
    @Max(65535)
    private Integer port;

    private String alias;

    private LocalDateTime lastActive;
    
    private Boolean isWorking;
}
