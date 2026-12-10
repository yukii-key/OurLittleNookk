package com.codetrio.spatialflow.nook

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun EditMemoryDialog(vm: NookViewModel, memory: NookMemory, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(memory.title) }
    var note by remember { mutableStateOf(memory.note) }
    var place by remember { mutableStateOf(memory.place) }
    var photos by remember { mutableStateOf(memory.photos) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                NookImages.toBase64Jpeg(vm.getApplication<Application>().contentResolver, uri)
            }
            if (data == null) vm.toast("Couldn’t read that picture 🥺")
            else if (photos.size < NookViewModel.MAX_PHOTOS) photos = photos + data
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit memory") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NookField(title, { title = it }, "Title", maxLength = 100)
                NookField(note, { note = it }, "Caption", maxLines = 4, maxLength = 500)
                NookField(place, { place = it }, "Place, e.g. a café or town", maxLength = 100)
                photos.forEachIndexed { i, _ ->
                    TextButton(onClick = { photos = photos.filterIndexed { j, _ -> j != i } }) {
                        Text("Remove picture ${i + 1}")
                    }
                }
                if (photos.size < NookViewModel.MAX_PHOTOS) {
                    TextButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text("📷 Add a picture") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (title.isBlank()) vm.toast("Add a title first 🌷")
                else if (photos.sumOf { it.length } > 800_000) vm.toast("Those pictures are too big 🥺")
                else {
                    val code = vm.roomCode.value
                    val changes = mapOf("title" to title.trim(), "note" to note.trim(), "photos" to photos, "place" to place.trim())
                    vm.viewModelScope.launch {
                        try { NookRepository.patch(code, "memories", memory.id, changes) }
                        catch (_: Exception) { vm.toast("Couldn’t save, try again 🥺") }
                    }
                    onDismiss()
                }
            }) { Text("Save changes") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
