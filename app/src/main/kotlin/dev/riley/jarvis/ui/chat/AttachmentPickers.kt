package dev.riley.jarvis.ui.chat

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** Opens the three system pickers. None of them needs a runtime permission. */
class AttachmentPickers(val camera: () -> Unit, val photos: () -> Unit, val files: () -> Unit)

private const val MaxPhotos = 10

@Composable
fun rememberAttachmentPickers(vm: ChatViewModel): AttachmentPickers {
    // Android's photo picker: the user picks; the app only ever sees those items.
    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MaxPhotos),
    ) { uris -> vm.addPicked(uris) }
    // The system file picker, any type.
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> vm.addPicked(uris) }
    // The phone's camera app writes the photo into our own folder through a FileProvider address.
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { saved -> vm.onCameraResult(saved) }

    return remember(vm) {
        AttachmentPickers(
            camera = {
                val target = vm.prepareCamera()
                try {
                    cameraLauncher.launch(target)
                } catch (e: ActivityNotFoundException) {
                    vm.onCameraResult(saved = false)
                    vm.reportError("No camera app found")
                }
            },
            photos = {
                photoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            files = {
                try {
                    fileLauncher.launch(arrayOf("*/*"))
                } catch (e: ActivityNotFoundException) {
                    vm.reportError("No file picker found")
                }
            },
        )
    }
}
