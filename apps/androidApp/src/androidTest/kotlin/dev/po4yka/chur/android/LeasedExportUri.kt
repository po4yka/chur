package dev.po4yka.chur.android

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

internal fun leasedExportUri(context: Context, file: File): Uri {
    ExportLeases.grant(file)
    return FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
}
