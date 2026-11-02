package com.smartcgpa.dto;

/**
 * Normalized coordinates for rendering highlighted excerpt bounding boxes on the PDF / image marksheet.
 */
public record BoundingBoxDto(
        float x,
        float y,
        float width,
        float height
) {}

