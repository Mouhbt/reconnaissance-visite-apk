package ma.adii.reconnaissance.offline;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ_CAMERA = 10, REQ_GALLERY = 11;
    private WebView web;
    private Uri photoUri;
    private TextRecognizer recognizer;

    public class Bridge {
        @JavascriptInterface
        public void copy(String text) {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("reconnaissance", text));
            toast("copié");
        }
        @JavascriptInterface
        public void camera() { runOnUiThread(MainActivity.this::openCamera); }
        @JavascriptInterface
        public void gallery() { runOnUiThread(MainActivity.this::openGallery); }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        web = new WebView(this);
        setContentView(web);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html");
    }

    private void toast(String m) { runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_SHORT).show()); }

    private void openCamera() {
        try {
            File dir = new File(getCacheDir(), "photos");
            dir.mkdirs();
            File f = new File(dir, "dum_" + System.currentTimeMillis() + ".jpg");
            photoUri = FileProvider.getUriForFile(this, "ma.adii.reconnaissance.offline.files", f);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, photoUri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_CAMERA);
        } catch (Exception e) { toast("caméra indisponible : " + e.getMessage()); }
    }

    private void openGallery() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(Intent.createChooser(i, "Photos de la DUM"), REQ_GALLERY);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK) return;
        List<Uri> uris = new ArrayList<>();
        if (req == REQ_CAMERA && photoUri != null) uris.add(photoUri);
        if (req == REQ_GALLERY && data != null) {
            if (data.getClipData() != null)
                for (int k = 0; k < data.getClipData().getItemCount(); k++) uris.add(data.getClipData().getItemAt(k).getUri());
            else if (data.getData() != null) uris.add(data.getData());
        }
        if (uris.isEmpty()) return;
        js("ocrStart(" + uris.size() + ")");
        recognize(uris, 0, new JSONArray());
    }

    private void recognize(List<Uri> uris, int idx, JSONArray out) {
        if (idx >= uris.size()) { js("ocrDone(" + JSONObject.quote(out.toString()) + ")"); return; }
        try {
            InputImage img = InputImage.fromFilePath(this, uris.get(idx));
            recognizer.process(img)
                .addOnSuccessListener(t -> { addLines(t, idx, out); recognize(uris, idx + 1, out); })
                .addOnFailureListener(e -> { toast("lecture impossible : " + e.getMessage()); recognize(uris, idx + 1, out); });
        } catch (Exception e) { toast("image illisible"); recognize(uris, idx + 1, out); }
    }

    private void addLines(Text t, int page, JSONArray out) {
        try {
            for (Text.TextBlock b : t.getTextBlocks())
                for (Text.Line l : b.getLines()) {
                    Rect r = l.getBoundingBox();
                    JSONObject o = new JSONObject();
                    o.put("t", l.getText());
                    o.put("p", page);
                    if (r != null) { o.put("x", r.left); o.put("y", r.top); o.put("w", r.width()); o.put("h", r.height()); }
                    out.put(o);
                }
        } catch (Exception ignored) {}
    }

    private void js(String code) { runOnUiThread(() -> web.evaluateJavascript(code, null)); }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
