package hu.eletpuzzle.app;

import android.content.Intent;
import android.util.Base64;
import androidx.core.content.FileProvider;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import android.content.ContentValues;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import com.getcapacitor.JSObject;
import java.io.OutputStream;
import java.io.File;
import java.io.FileOutputStream;

/** Tartalék változat: jelentés megosztása. A lépésszám ebben a változatban kézzel adható meg. */
@CapacitorPlugin(name = "LifeNative")
public class LifeNativePlugin extends Plugin {
    @PluginMethod
    public void getSteps(PluginCall call) {
        call.reject("health_connect_unavailable");
    }

    @PluginMethod
    public void shareReport(PluginCall call) {
        try {
            String b64 = call.getString("base64");
            if (b64 == null || b64.isEmpty()) { call.reject("no_data"); return; }
            String fn = call.getString("filename", "jelentes.pdf").replaceAll("[^A-Za-z0-9._-]", "_");
            File dir = new File(getContext().getCacheDir(), "reports");
            dir.mkdirs();
            File f = new File(dir, fn);
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(Base64.decode(b64, Base64.DEFAULT)); }
            android.net.Uri uri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", f);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/pdf");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, call.getString("subject", ""));
            send.putExtra(Intent.EXTRA_TEXT, call.getString("text", ""));
            String to = call.getString("to", "");
            if (to != null && !to.isEmpty()) send.putExtra(Intent.EXTRA_EMAIL, new String[]{to});
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, "Küldés");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(chooser);
            call.resolve();
        } catch (Exception e) {
            call.reject(e.getMessage() == null ? "error" : e.getMessage());
        }
    }

    @PluginMethod
    public void saveImage(PluginCall call) {
        try {
            String b64 = call.getString("base64");
            if (b64 == null || b64.isEmpty()) { call.reject("no_data"); return; }
            String name = call.getString("filename", "karesz.jpg").replaceAll("[^A-Za-z0-9._-]", "_");
            String folder = call.getString("folder", "").replaceAll("[^A-Za-z0-9_-]", "_");
            byte[] data = Base64.decode(b64, Base64.DEFAULT);
            String rel = "Pictures/Karesz" + (folder.isEmpty() ? "" : "/" + folder);
            android.content.Context ctx = getContext();
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, rel);
                v.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri uri = ctx.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new Exception("insert_failed");
                try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) { os.write(data); }
                v.clear();
                v.put(MediaStore.Images.Media.IS_PENDING, 0);
                ctx.getContentResolver().update(uri, v, null, null);
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Karesz/" + folder);
                dir.mkdirs();
                File f = new File(dir, name);
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
                MediaScannerConnection.scanFile(ctx, new String[]{f.getAbsolutePath()}, new String[]{"image/jpeg"}, null);
            }
            JSObject o = new JSObject();
            o.put("path", rel + "/" + name);
            call.resolve(o);
        } catch (Exception e) {
            call.reject(e.getMessage() == null ? "error" : e.getMessage());
        }
    }
}
