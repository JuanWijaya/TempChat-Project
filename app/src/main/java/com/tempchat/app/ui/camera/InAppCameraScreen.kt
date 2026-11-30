package com.tempchat.app.ui.camera

import android.graphics.Bitmap
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tempchat.app.R
import com.tempchat.app.media.PhotoMediaHelper
import com.tempchat.app.storage.TempStorageCleaner
import com.tempchat.app.transfer.AttachmentFileHelper
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CapturedPhotoPreview(
    val filePath: String,
    val sizeBytes: Long,
)

@Composable
fun InAppCameraScreen(
    storageCleaner: TempStorageCleaner,
    onSendPhoto: (CapturedPhotoPreview) -> Unit,
    onCloseCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var hasBackCamera by remember { mutableStateOf(true) }
    var hasFrontCamera by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var isCapturing by remember { mutableStateOf(false) }
    var capturedPhoto by remember { mutableStateOf<CapturedPhotoPreview?>(null) }
    var imageCaptureUseCase by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraProviderRef?.unbindAll()
        }
    }

    if (capturedPhoto == null) {
        LaunchedEffect(lensFacing) {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener(
                {
                    try {
                        val provider = providerFuture.get()
                        cameraProviderRef = provider
                        hasBackCamera = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                        hasFrontCamera = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)

                        val resolvedLens = when {
                            lensFacing == CameraSelector.LENS_FACING_BACK && hasBackCamera ->
                                CameraSelector.LENS_FACING_BACK
                            lensFacing == CameraSelector.LENS_FACING_FRONT && hasFrontCamera ->
                                CameraSelector.LENS_FACING_FRONT
                            hasBackCamera -> CameraSelector.LENS_FACING_BACK
                            hasFrontCamera -> CameraSelector.LENS_FACING_FRONT
                            else -> {
                                cameraError = context.getString(R.string.camera_unavailable_message)
                                return@addListener
                            }
                        }

                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val capture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                            .build()

                        val selector = CameraSelector.Builder()
                            .requireLensFacing(resolvedLens)
                            .build()

                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                        imageCaptureUseCase = capture
                        cameraError = null
                    } catch (_: Exception) {
                        cameraError = context.getString(R.string.camera_bind_failed_message)
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Black,
    ) { innerPadding ->
        val preview = capturedPhoto
        if (preview == null) {
            CameraViewfinderContent(
                previewView = previewView,
                cameraError = cameraError,
                canSwitchLens = hasBackCamera && hasFrontCamera,
                isCapturing = isCapturing,
                onSwitchLens = {
                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                        CameraSelector.LENS_FACING_FRONT
                    } else {
                        CameraSelector.LENS_FACING_BACK
                    }
                },
                onClose = {
                    cameraProviderRef?.unbindAll()
                    onCloseCamera()
                },
                onCaptureClick = {
                    val capture = imageCaptureUseCase ?: return@CameraViewfinderContent
                    if (isCapturing) return@CameraViewfinderContent
                    isCapturing = true
                    val targetFile = storageCleaner.createTempAttachmentFile(
                        attachmentId = UUID.randomUUID().toString(),
                        fileName = "camera_photo.jpg",
                        directionPrefix = "cam",
                    )
                    val outputOpts = ImageCapture.OutputFileOptions.Builder(targetFile).build()
                    capture.takePicture(
                        outputOpts,
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                scope.launch {
                                    val optimized = withContext(Dispatchers.IO) {
                                        runCatching {
                                            PhotoMediaHelper.optimizeCapturedJpeg(targetFile)
                                        }
                                    }
                                    isCapturing = false
                                    optimized.fold(
                                        onSuccess = { sizeBytes ->
                                            cameraProviderRef?.unbindAll()
                                            capturedPhoto = CapturedPhotoPreview(
                                                filePath = targetFile.absolutePath,
                                                sizeBytes = sizeBytes,
                                            )
                                        },
                                        onFailure = {
                                            storageCleaner.deleteTempFile(targetFile.absolutePath)
                                            cameraError = context.getString(R.string.camera_capture_failed_message)
                                        },
                                    )
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                isCapturing = false
                                storageCleaner.deleteTempFile(targetFile.absolutePath)
                                cameraError = context.getString(R.string.camera_capture_failed_message)
                            }
                        },
                    )
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            CameraCapturedPreviewContent(
                preview = preview,
                onRetake = {
                    val pathToDelete = preview.filePath
                    capturedPhoto = null
                    scope.launch(Dispatchers.IO) {
                        storageCleaner.deleteTempFile(pathToDelete)
                    }
                },
                onClose = {
                    val pathToDelete = preview.filePath
                    capturedPhoto = null
                    scope.launch(Dispatchers.IO) {
                        storageCleaner.deleteTempFile(pathToDelete)
                    }
                    onCloseCamera()
                },
                onSend = {
                    onSendPhoto(preview)
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }
}

@Composable
private fun CameraViewfinderContent(
    previewView: PreviewView,
    cameraError: String?,
    canSwitchLens: Boolean,
    isCapturing: Boolean,
    onSwitchLens: () -> Unit,
    onClose: () -> Unit,
    onCaptureClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.background(Color.Black),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onClose,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.action_close),
                    color = Color.White,
                )
            }

            if (canSwitchLens) {
                OutlinedButton(
                    onClick = onSwitchLens,
                    enabled = !isCapturing,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_switch_camera),
                        color = Color.White,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (cameraError != null) {
                Surface(
                    modifier = Modifier.padding(24.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = cameraError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Button(
                onClick = onCaptureClick,
                enabled = cameraError == null && !isCapturing,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                if (isCapturing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.action_take_photo),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraCapturedPreviewContent(
    preview: CapturedPhotoPreview,
    onRetake: () -> Unit,
    onClose: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = preview.filePath) {
        value = withContext(Dispatchers.IO) {
            PhotoMediaHelper.decodeSampledBitmap(preview.filePath, 1600)
        }
    }

    Column(
        modifier = modifier.background(Color.Black),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${stringResource(R.string.camera_preview_title)} · ${AttachmentFileHelper.formatByteSize(preview.sizeBytes)}",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            OutlinedButton(
                onClick = onClose,
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Text(
                    text = stringResource(R.string.action_close),
                    color = Color.White,
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val loaded = bitmap
            if (loaded != null) {
                Image(
                    bitmap = loaded.asImageBitmap(),
                    contentDescription = stringResource(R.string.camera_preview_title),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                CircularProgressIndicator(color = Color.White)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.camera_preview_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onRetake,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                ) {
                    Text(text = stringResource(R.string.action_retake_photo))
                }
                Button(
                    onClick = onSend,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp),
                ) {
                    Text(text = stringResource(R.string.action_send))
                }
            }
        }
    }
}
