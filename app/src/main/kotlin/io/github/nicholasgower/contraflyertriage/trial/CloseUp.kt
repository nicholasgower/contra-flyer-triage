package io.github.nicholasgower.contraflyertriage.trial

import android.content.Context
import android.graphics.Bitmap
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.takePicture
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.lifecycle.LifecycleOwner

class CloseUpPhoto(val jpeg: ByteArray, val bitmap: Bitmap, val rotation: Int)

/** Takes one full-size photo. ARCore must have released the camera first. */
suspend fun takeCloseUp(context: Context, owner: LifecycleOwner, displayRotation: Int): CloseUpPhoto {
    val provider = ProcessCameraProvider.awaitInstance(context)
    val capture = ImageCapture.Builder()
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
        .setTargetRotation(displayRotation)
        .build()
    try {
        provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, capture)
        return capture.takePicture().use { image ->
            val bitmap = image.toBitmap()
            val buffer = image.planes[0].buffer.apply { rewind() }
            val jpeg = ByteArray(buffer.remaining()).also(buffer::get)
            CloseUpPhoto(jpeg, bitmap, image.imageInfo.rotationDegrees)
        }
    } finally {
        provider.unbindAll()
    }
}
