package com.source.open.dto;

import java.util.List;

/**
 * Body for the bulk delete/move endpoints. Items are filecodes (files and
 * folders both have one); destination is a folder path relative to the shared
 * root ("" = the root itself) and is only used by move.
 */
public record BulkFileRequest(List<String> filecodes, String destination) {
}
