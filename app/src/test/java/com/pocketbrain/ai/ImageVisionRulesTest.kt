package com.pocketbrain.ai

import org.junit.Assert.*
import org.junit.Test

class ImageVisionRulesTest {
    @Test fun formatsSceneLabelsAndObjectLocations() {
        val report = ImageVisionRules.format(
            labels = listOf(VisualLabel("Car", 0.91f), VisualLabel("Road", 0.82f)),
            objects = listOf(
                VisualObject(listOf(VisualLabel("Vehicle", 0.88f)), 100, 50, 500, 450)
            ),
            imageWidth = 1000,
            imageHeight = 500
        )
        assertTrue(report.contains("Car (91%)"))
        assertTrue(report.contains("Road (82%)"))
        assertTrue(report.contains("Vehicle (88%)"))
        assertTrue(report.contains("x=10–50%"))
        assertTrue(report.contains("y=10–90%"))
        assertTrue(report.contains("не OCR"))
    }

    @Test fun filtersLowConfidenceLabelsAndReportsUncertainImage() {
        val report = ImageVisionRules.format(
            labels = listOf(VisualLabel("Unclear", 0.2f)),
            objects = emptyList(),
            imageWidth = 640,
            imageHeight = 480
        )
        assertFalse(report.contains("Unclear"))
        assertTrue(report.contains("не смогло уверенно определить"))
    }

    @Test fun safelyClampsObjectCoordinatesAndConfidence() {
        val report = ImageVisionRules.format(
            labels = emptyList(),
            objects = listOf(VisualObject(listOf(VisualLabel("Object", 1.5f)), -10, -20, 900, 700)),
            imageWidth = 800,
            imageHeight = 600
        )
        assertTrue(report.contains("Object (100%)"))
        assertTrue(report.contains("x=0–100%"))
        assertTrue(report.contains("y=0–100%"))
    }
}
