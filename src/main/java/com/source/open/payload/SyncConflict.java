package com.source.open.payload;

/**
 * A detected sync conflict: the remote file's metadata plus which peer it
 * came from, so the frontend has the baseUrl it needs to call
 * POST /api/sync/resolve without guessing it.
 */
public record SyncConflict(FileMeta remote, String baseUrl) {
}
