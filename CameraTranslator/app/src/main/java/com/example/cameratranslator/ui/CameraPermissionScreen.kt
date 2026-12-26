package com.example.cameratranslator.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState

/** Shows [content] once the camera may be used; translating photos works without it. */
@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun CameraPermissionGate(onNavigateToPicker: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var blocked by rememberSaveable { mutableStateOf(false) }
    val permission = rememberPermissionState(Manifest.permission.CAMERA) { granted ->
        // Refused without a rationale: Android will not show the dialog again.
        blocked = !granted && context.findActivity()?.let {
            !ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
        } == true
    }
    if (permission.status.isGranted) {
        content()
        return
    }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("即時翻譯需要使用相機")
        if (blocked) Text("相機權限已被拒絕，請到系統設定中開啟")
        Button(onClick = {
            if (blocked) {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                )
            } else {
                permission.launchPermissionRequest()
            }
        }) { Text(if (blocked) "開啟系統設定" else "允許使用相機") }
        OutlinedButton(onClick = onNavigateToPicker) { Text("改用相簿翻譯") }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
