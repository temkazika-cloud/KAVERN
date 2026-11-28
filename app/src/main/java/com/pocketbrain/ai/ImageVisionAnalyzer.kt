package com.pocketbrain.ai

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class VisualLabel(val name: String, val confidence: Float)

internal data class VisualObject(
    val labels: List<VisualLabel>,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

/** Combines on-device scene labeling (400+ label classes) with object boxes and coarse categories. */
internal class ImageVisionAnalyzer(context: Context) {
    private val appContext = context.applicationContext

    suspend fun analyze(uri: Uri): String = withContext(Dispatchers.IO) {
        val image = InputImage.fromFilePath(appContext, uri)
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
        val detector = ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects()
                .enableClassification()
                .build()
        )
        try {
            val labelsTask = labeler.process(image)
            val objectsTask = detector.process(image)
            val labels = runCatching { labelsTask.awaitResult() }
                .getOrDefault(emptyList())
                .map { VisualLabel(it.text, it.confidence) }
            val objects = runCatching { objectsTask.awaitResult() }
                .getOrDefault(emptyList())
                .map { detected ->
                    val bounds = detected.boundingBox
                    VisualObject(
                        labels = detected.labels.map { VisualLabel(it.text, it.confidence) },
                        left = bounds.left,
                        top = bounds.top,
                        right = bounds.right,
                        bottom = bounds.bottom
                    )
                }
            ImageVisionRules.format(labels, objects, image.width, image.height)
        } finally {
            labeler.close()
            detector.close()
        }
    }
}

private suspend fun <T> Task<T>.awaitResult(): T =
    suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { result ->
            if (continuation.isActive) continuation.resume(result)
        }
        addOnFailureListener { error ->
            if (continuation.isActive) continuation.resumeWithException(error)
        }
        addOnCanceledListener {
            if (continuation.isActive) continuation.cancel()
        }
    }

internal object ImageVisionRules {
    fun format(
        labels: List<VisualLabel>,
        objects: List<VisualObject>,
        imageWidth: Int,
        imageHeight: Int
    ): String {
        val confidentLabels = labels
            .filter { it.name.isNotBlank() && it.confidence >= 0.35f }
            .distinctBy { it.name.lowercase() }
            .sortedByDescending { it.confidence }
            .take(10)
        val detectedObjects = objects.take(5)
        if (confidentLabels.isEmpty() && detectedObjects.isEmpty()) {
            return "Автоматическое распознавание изображения не смогло уверенно определить содержимое. Не угадывай объекты."
        }
        return buildString {
            append("Автоматический визуальный анализ изображения (это компьютерное зрение, не OCR и не описание каждого пикселя). ")
            append("Результаты вероятностные: не выдавай догадки за факт. Размер кадра: ")
            append(imageWidth.coerceAtLeast(0)).append("×").append(imageHeight.coerceAtLeast(0)).append(".\n")
            if (confidentLabels.isNotEmpty()) {
                append("Распознанные признаки и категории: ")
                append(confidentLabels.joinToString("; ") {
                    it.name + " (" + (it.confidence.coerceIn(0f, 1f) * 100).toInt() + "%)"
                })
                append(".\n")
            }
            if (detectedObjects.isNotEmpty()) {
                append("Обнаруженные объекты и их примерное положение в кадре:\n")
                detectedObjects.forEachIndexed { index, item ->
                    val category = item.labels
                        .filter { it.name.isNotBlank() }
                        .maxByOrNull { it.confidence }
                    val name = category?.name ?: "объект без уверенной категории"
                    val confidence = category?.let { " (" + (it.confidence.coerceIn(0f, 1f) * 100).toInt() + "%)" }.orEmpty()
                    val width = imageWidth.coerceAtLeast(1)
                    val height = imageHeight.coerceAtLeast(1)
                    val left = (item.left.coerceIn(0, width) * 100 / width)
                    val top = (item.top.coerceIn(0, height) * 100 / height)
                    val right = (item.right.coerceIn(0, width) * 100 / width)
                    val bottom = (item.bottom.coerceIn(0, height) * 100 / height)
                    append(index + 1).append(". ").append(name).append(confidence)
                    append("; область примерно: x=").append(left).append("–").append(right)
                    append("%, y=").append(top).append("–").append(bottom).append("% от кадра.\n")
                }
            }
            append("Используй эти признаки как подсказки, а не как безошибочную истину. Если пользователь спрашивает о мелких деталях, тексте или точной модели предмета, честно укажи, что классификатор этого не подтвердил.")
        }
    }
}
