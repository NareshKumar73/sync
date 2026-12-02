package com.source.open.dto;

import java.util.List;

import com.source.open.entity.InstanceNode;

/**
 * One peer's matches for a global search - the fan-out across registered
 * nodes happens server-side (NetworkController) instead of from the
 * browser, so a future peer-to-peer auth scheme wouldn't need CORS/
 * mixed-content workarounds in the frontend.
 */
public record GlobalSearchResult(InstanceNode node, List<FileMeta> files) {
}
