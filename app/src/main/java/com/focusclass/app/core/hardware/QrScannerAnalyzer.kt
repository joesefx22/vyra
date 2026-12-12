package com.focusclass.app.core.hardware

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.focusclass.app.core.utils.FocusPayload
import com.focusclass.app.core.utils.PayloadParser
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.atomic.AtomicBoolean

class QrScannerAnalyzer(
    private val cooldownMs: Long = 1500L,
    private val onValidPayload: (FocusPayload) -> Unit,
    private val onInvalidQr: (String) -> Unit = {}
) : ImageAnalysis.Analyzer {

    private val scanner: BarcodeScanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
    )

    private val isPaused = AtomicBoolean(false)
    @Volatile
    private var lastTriggerElapsedMs: Long = 0L

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (isPaused.get()) {
            imageProxy.close()
            return
        }

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromMediaImage(
            mediaImage,
            imageProxy.imageInfo.rotationDegrees
        )

        scanner.process(inputImage)
            .addOnSuccessListener { barcodes ->
                if (barcodes.isEmpty() || isPaused.get()) return@addOnSuccessListener

                val now = SystemClock.elapsedRealtime()
                if (now - lastTriggerElapsedMs < cooldownMs) return@addOnSuccessListener

                val rawValue = barcodes.firstOrNull()?.rawValue?.trim().orEmpty()
                if (rawValue.isEmpty()) return@addOnSuccessListener

                val parsed = PayloadParser.parse(rawValue)
                lastTriggerElapsedMs = now

                if (parsed != null) {
                    isPaused.set(true)
                    onValidPayload(parsed)
                } else {
                    onInvalidQr(rawValue)
                }
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    fun resumeScanning() {
        isPaused.set(false)
    }

    fun close() {
        isPaused.set(true)
        runCatching { scanner.close() }
    }
}
