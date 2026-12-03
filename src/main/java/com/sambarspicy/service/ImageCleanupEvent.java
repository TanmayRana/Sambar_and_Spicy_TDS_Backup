package com.sambarspicy.service;

/**
 * Internal Spring application event representing an obsolete or rolled-back managed image path
 * to be cleaned up asynchronously off the HTTP request thread.
 */
public record ImageCleanupEvent(
        String imagePath,
        boolean checkReferences
) {
}
