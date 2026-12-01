package com.source.open.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Typed replacement for the old @Value("${app.storage.limit:...}") on
 * StorageService. A plain numeric value (as already used in
 * application.properties) binds as bytes; "25GB"-style values also work.
 */
@ConfigurationProperties(prefix = "app.storage")
public record AppStorageProperties(@DefaultValue("26843545600") DataSize limit) {
}
