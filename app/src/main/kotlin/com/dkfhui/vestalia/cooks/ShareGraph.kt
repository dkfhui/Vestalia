package com.dkfhui.vestalia.cooks

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.core.content.FileProvider
import com.dkfhui.vestalia.R
import com.dkfhui.vestalia.live.Cook
import com.dkfhui.vestalia.live.ProbeHistory
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves the cook's graph as a PNG and offers it to other apps, including Files and Drive. */
fun shareGraph(context: Context, cook: Cook, history: List<ProbeHistory>) {
    val folder = File(context.cacheDir, "graphs")
    val day = cook.startMillis?.let { SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date(it)) }
    val file = File(folder, "vestalia-cook-${day ?: cook.id}.png")
    try {
        folder.mkdirs()
        file.outputStream().use { graphImage(context, cook, history).compress(Bitmap.CompressFormat.PNG, 100, it) }
    } catch (_: IOException) {
        Toast.makeText(context, R.string.share_failed, Toast.LENGTH_LONG).show()
        return
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Lets the share sheet show a preview.
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, context.getString(R.string.share_graph)))
}
