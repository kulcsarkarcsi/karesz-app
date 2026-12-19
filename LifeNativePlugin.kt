package hu.eletpuzzle.app

import android.content.ContentValues
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.activity.result.ActivityResult
import androidx.core.content.FileProvider
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.ActivityCallback
import com.getcapacitor.annotation.CapacitorPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Natív híd: lépésszám (Health Connect) és jelentés megosztása/e-mailben küldése. */
@CapacitorPlugin(name = "LifeNative")
class LifeNativePlugin : Plugin() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val readSteps = HealthPermission.getReadPermission(StepsRecord::class)

    @PluginMethod
    fun getSteps(call: PluginCall) {
        val ctx = context
        if (HealthConnectClient.getSdkStatus(ctx) != HealthConnectClient.SDK_AVAILABLE) {
            call.reject("health_connect_unavailable")
            return
        }
        val client = HealthConnectClient.getOrCreate(ctx)
        scope.launch {
            try {
                val granted = client.permissionController.getGrantedPermissions()
                if (!granted.contains(readSteps)) {
                    val intent = PermissionController.createRequestPermissionResultContract()
                        .createIntent(ctx, setOf(readSteps))
                    startActivityForResult(call, intent, "permResult")
                    return@launch
                }
                call.resolve(readDay(client, call.getString("date")))
            } catch (e: Exception) {
                call.reject(e.message ?: "error")
            }
        }
    }

    @ActivityCallback
    private fun permResult(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        scope.launch {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val granted = client.permissionController.getGrantedPermissions()
                if (granted.contains(readSteps)) call.resolve(readDay(client, call.getString("date")))
                else call.reject("permission_denied")
            } catch (e: Exception) {
                call.reject(e.message ?: "error")
            }
        }
    }

    private suspend fun readDay(client: HealthConnectClient, date: String?): JSObject {
        val zone = ZoneId.systemDefault()
        val d = if (date.isNullOrEmpty()) LocalDate.now(zone) else LocalDate.parse(date)
        val start = d.atStartOfDay(zone).toInstant()
        val end = d.plusDays(1).atStartOfDay(zone).toInstant()
        val res = client.aggregate(
            AggregateRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(start, end)
            )
        )
        val o = JSObject()
        o.put("steps", res[StepsRecord.COUNT_TOTAL] ?: 0L)
        return o
    }

    @PluginMethod
    fun shareReport(call: PluginCall) {
        try {
            val b64 = call.getString("base64")
            if (b64.isNullOrEmpty()) { call.reject("no_data"); return }
            val name = (call.getString("filename") ?: "jelentes.pdf").replace(Regex("[^A-Za-z0-9._-]"), "_")
            val dir = File(context.cacheDir, "reports").apply { mkdirs() }
            val f = File(dir, name)
            f.writeBytes(Base64.decode(b64, Base64.DEFAULT))
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, call.getString("subject") ?: "")
                putExtra(Intent.EXTRA_TEXT, call.getString("text") ?: "")
                val to = call.getString("to")
                if (!to.isNullOrEmpty()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "Küldés")
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(chooser)
            call.resolve()
        } catch (e: Exception) {
            call.reject(e.message ?: "error")
        }
    }

    @PluginMethod
    fun saveImage(call: PluginCall) {
        try {
            val b64 = call.getString("base64")
            if (b64.isNullOrEmpty()) { call.reject("no_data"); return }
            val name = (call.getString("filename") ?: "karesz.jpg").replace(Regex("[^A-Za-z0-9._-]"), "_")
            val folder = (call.getString("folder") ?: "").replace(Regex("[^A-Za-z0-9_-]"), "_")
            val data = Base64.decode(b64, Base64.DEFAULT)
            val rel = "Pictures/Karesz" + (if (folder.isEmpty()) "" else "/$folder")
            val ctx = context
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, rel)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
                    ?: throw Exception("insert_failed")
                ctx.contentResolver.openOutputStream(uri)!!.use { it.write(data) }
                v.clear()
                v.put(MediaStore.Images.Media.IS_PENDING, 0)
                ctx.contentResolver.update(uri, v, null, null)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Karesz/$folder")
                dir.mkdirs()
                val f = File(dir, name)
                f.writeBytes(data)
                MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), arrayOf("image/jpeg"), null)
            }
            val o = JSObject()
            o.put("path", "$rel/$name")
            call.resolve(o)
        } catch (e: Exception) {
            call.reject(e.message ?: "error")
        }
    }
}
