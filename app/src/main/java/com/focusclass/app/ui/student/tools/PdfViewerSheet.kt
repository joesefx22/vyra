package com.focusclass.app.ui.student.tools

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerSheet(
    pdfUrl: String?,
    sessionId: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pageCount by remember { mutableIntStateOf(0) }
    var currentPageIndex by remember { mutableIntStateOf(0) }
    var currentPageBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var fileDescriptor by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var pdfRenderer by remember { mutableStateOf<PdfRenderer?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { pdfRenderer?.close() }
            runCatching { fileDescriptor?.close() }
        }
    }

    LaunchedEffect(pdfUrl, sessionId) {
        if (pdfUrl.isNullOrBlank()) {
            isLoading = false
            errorMessage = "لم يُرفق المدرس ملف PDF لهذه الحصة."
            return@LaunchedEffect
        }

        isLoading = true
        errorMessage = null

        val loadResult = withContext(Dispatchers.IO) {
            runCatching {
                val cachedFile = File(context.cacheDir, "session_$sessionId.pdf")
                if (!cachedFile.exists() || cachedFile.length() == 0L) {
                    val conn = (URL(pdfUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 15_000
                        instanceFollowRedirects = true
                    }
                    conn.inputStream.use { input ->
                        cachedFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    conn.disconnect()
                }
                val pfd = ParcelFileDescriptor.open(cachedFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                pfd to renderer
            }
        }

        loadResult.fold(
            onSuccess = { (pfd, renderer) ->
                fileDescriptor = pfd
                pdfRenderer = renderer
                pageCount = renderer.pageCount
                currentPageIndex = 0
                isLoading = false
            },
            onFailure = {
                isLoading = false
                errorMessage = "تعذر تحميل ملف الـ PDF. تأكد من صحة الرابط المباشر للملف واتصال الإنترنت."
            }
        )
    }

    LaunchedEffect(pdfRenderer, currentPageIndex) {
        val renderer = pdfRenderer ?: return@LaunchedEffect
        if (currentPageIndex !in 0 until renderer.pageCount) return@LaunchedEffect

        currentPageBitmap = withContext(Dispatchers.Default) {
            val page = renderer.openPage(currentPageIndex)
            try {
                val scale = 2
                val bmp = Bitmap.createBitmap(
                    page.width * scale,
                    page.height * scale,
                    Bitmap.Config.ARGB_8888
                )
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            } finally {
                page.close()
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "ملخص الحصة (PDF)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isLoading -> CircularProgressIndicator()
                    errorMessage != null -> Text(
                        text = errorMessage.orEmpty(),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(20.dp)
                    )
                    currentPageBitmap != null -> Image(
                        bitmap = currentPageBitmap!!.asImageBitmap(),
                        contentDescription = "صفحة PDF",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (pageCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { if (currentPageIndex > 0) currentPageIndex-- },
                        enabled = currentPageIndex > 0
                    ) {
                        Text("السابقة")
                    }
                    Text(
                        text = "صفحة ${currentPageIndex + 1} من $pageCount",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    FilledTonalButton(
                        onClick = { if (currentPageIndex < pageCount - 1) currentPageIndex++ },
                        enabled = currentPageIndex < pageCount - 1
                    ) {
                        Text("التالية")
                    }
                }
            }
        }
    }
}
