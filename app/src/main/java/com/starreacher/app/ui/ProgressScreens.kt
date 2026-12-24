package com.starreacher.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.starreacher.app.data.PhotoProcessing
import com.starreacher.app.data.ProgressPhoto
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Progress photos: add from the gallery, label with body weight/note, delete. Newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotosScreen(vm: StarReacherViewModel, snackbar: SnackbarHostState) {
    val photos by vm.photos.collectAsState()
    var editing by remember { mutableStateOf<ProgressPhoto?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.addPhoto(uri)
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Progress photos") },
                navigationIcon = {
                    IconButton(onClick = { vm.closePhotos() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { picker.launch("image/*") }) {
                        Icon(Icons.Default.Add, contentDescription = "Add photo")
                    }
                },
            )
        },
    ) { padding ->
        if (photos.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("No progress photos yet", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Add photos every few weeks. The AI coach can look at the most recent ones when it designs a new iteration of your program.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "hint") {
                    Text(
                        "The 4 most recent photos are sent to the AI when you create a new program iteration. Photos and their labels are backed up with your FTP/SMB sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(photos, key = { it.id }) { photo ->
                    PhotoCard(
                        photo = photo,
                        bitmap = remember(photo.id) { PhotoProcessing.previewBitmap(vm.photoFile(photo)) },
                        onEdit = { editing = photo },
                        onDelete = { vm.deletePhoto(photo.id) },
                    )
                }
            }
        }
    }

    val e = editing
    if (e != null) {
        PhotoEditDialog(
            photo = e,
            onDismiss = { editing = null },
            onSave = { updated ->
                vm.updatePhoto(updated)
                editing = null
            },
        )
    }
}

@Composable
private fun PhotoCard(
    photo: ProgressPhoto,
    bitmap: android.graphics.Bitmap?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Progress photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(84.dp).clip(RoundedCornerShape(10.dp)),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    photoDate(photo.createdAt),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (photo.weight.isNotBlank()) {
                    Text(
                        "Body weight ${photo.weight}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (photo.note.isNotBlank()) {
                    Text(
                        photo.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit") }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
        }
    }
}

@Composable
private fun PhotoEditDialog(
    photo: ProgressPhoto,
    onDismiss: () -> Unit,
    onSave: (ProgressPhoto) -> Unit,
) {
    var weight by remember(photo.id) { mutableStateOf(photo.weight) }
    var note by remember(photo.id) { mutableStateOf(photo.note) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit photo") },
        text = {
            Column {
                OutlinedTextField(
                    value = weight,
                    onValueChange = { weight = it },
                    label = { Text("Body weight") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(photo.copy(weight = weight.trim(), note = note.trim())) }) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Dialog launched from a program's menu to design the next iteration with the AI coach. */
@Composable
fun IterationDialog(
    programName: String,
    photoCount: Int,
    busy: Boolean,
    onDismiss: () -> Unit,
    onRun: (String, Boolean) -> Unit,
) {
    var note by remember { mutableStateOf("") }
    var usePhotos by remember { mutableStateOf(photoCount > 0) }
    val usedPhotos = photoCount.coerceAtMost(4)
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("New AI iteration") },
        text = {
            Column {
                Text(
                    "The coach reads your logged workouts and profile goals" +
                        (if (usedPhotos > 0) " plus your $usedPhotos most recent progress photo${if (usedPhotos > 1) "s" else ""}" else "") +
                        ", then writes the next version of \"$programName\". The current program is kept.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Anything to focus on? (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (usedPhotos > 0) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = usePhotos, onCheckedChange = { usePhotos = it }, enabled = !busy)
                        Spacer(Modifier.width(8.dp))
                        Text("Include $usedPhotos progress photo${if (usedPhotos > 1) "s" else ""}")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = { onRun(note.trim(), usePhotos && usedPhotos > 0) },
            ) { Text("Design iteration") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun photoDate(millis: Long): String =
    SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))
