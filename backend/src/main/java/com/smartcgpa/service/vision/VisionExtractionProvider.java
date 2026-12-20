package com.smartcgpa.service.vision;

import com.smartcgpa.dto.RawVisionObservationDto;

/**
 * Provider-independent interface for AI-assisted vision extraction of academic documents.
 *
 * <p>Implementations wrap a specific AI model (e.g. Gemini, future open-weight models)
 * and return raw, unverified observations. All fields in the returned DTO are treated
 * as unverified until validated by the AcademicDataResolver against official curriculum
 * records.</p>
 *
 * <h3>Safety contract</h3>
 * <ul>
 *   <li>Vision providers must never assign {@code CreditSource.VERIFIED}.</li>
 *   <li>Vision providers must never compute SGPA or CGPA.</li>
 *   <li>All credits returned are unverified observations.</li>
 * </ul>
 */
public interface VisionExtractionProvider {

    /**
     * Unique identifier for this provider (e.g. "gemini-3.5-flash-lite").
     */
    String getProviderId();

    /**
     * Whether this provider is currently available (API key configured, not circuit-broken).
     */
    boolean isAvailable();

    /**
     * Machine-readable availability detail so callers can surface WHY Vision
     * was skipped instead of failing silently (round 3: a circuit-breaker
     * cooldown looked identical to "Vision returned nothing").
     * One of {@code "available"}, {@code "not-configured"} (no API key), or
     * {@code "circuit-open"} (quota/failure cooldown). Default derives from
     * {@link #isAvailable()} without distinguishing the reason; providers
     * that know the reason override this. May return {@code null} from
     * mocks that do not delegate default methods -- callers must cope.
     */
    default String availabilityDetail() {
        return isAvailable() ? "available" : "unavailable";
    }

    /**
     * Extract structured academic observations from a document image.
     *
     * @param imageBytes  raw image bytes (PNG/JPEG) of a single page
     * @param mimeType    image MIME type ("image/png" or "image/jpeg")
     * @param contextHint optional free-text hint (e.g. "Anna University semester marksheet")
     * @return unverified observations; {@code success=false} on provider errors
     */
    RawVisionObservationDto extractFromImage(byte[] imageBytes, String mimeType, String contextHint);

    /**
     * As {@link #extractFromImage(byte[], String, String)} with a hard cap on
     * total provider time (across any key failover), so Vision can be clamped
     * to whatever remains of the caller's parse deadline instead of stacking
     * its own full timeout on top of slow OCR.
     *
     * <p>Default delegates to the 3-arg method so existing providers/mocks
     * keep working; providers with a configurable timeout override it.</p>
     *
     * @param timeoutMs maximum total milliseconds for this call; {@code <= 0}
     *                  means "provider default"
     */
    default RawVisionObservationDto extractFromImage(byte[] imageBytes, String mimeType, String contextHint,
                                                     long timeoutMs) {
        return extractFromImage(imageBytes, mimeType, contextHint);
    }
}

