package com.example.cameratranslator.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.cameratranslator.core.MainViewModel
import com.example.cameratranslator.overlay.TranslationOverlay

@Composable
fun ImagePickerScreen(viewModel: MainViewModel) {
    val photo by viewModel.photo.collectAsState()

    DisposableEffect(Unit) {
        onDispose { viewModel.clearPhoto() }
    }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.translatePhoto(uri)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Button(onClick = {
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }, modifier = Modifier.padding(16.dp)) {
            Text("從相簿選擇")
        }

        photo.status?.let { Text(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            photo.bitmap?.let { b ->
                Image(
                    bitmap = remember(b) { b.asImageBitmap() },
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                TranslationOverlay(
                    textElements = photo.textElements,
                    showOriginal = false,
                    opacity = viewModel.overlayOpacity,
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}
