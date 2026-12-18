package az.innab.excel;

import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.core.content.FileProvider;
import com.getcapacitor.BridgeActivity;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * İnnab Excel tətbiqi: saytı (capacitor.config.json-dakı server.url) açır.
 * Əlavə olaraq sayt üçün "InnabNative" körpüsü verir:
 *  - saveFile: Excel və digər faylları telefonun "Yükləmələr" qovluğuna yazır və açır;
 *  - print / printHtml: çap və ya PDF kimi saxlama pəncərəsini açır.
 * Telefonun "geri" düyməsi əvvəlki səhifəyə qayıdır, ilk səhifədə isə tətbiqi bağlayır.
 */
public class MainActivity extends BridgeActivity {

    private WebView printView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);

        WebView web = getBridge().getWebView();
        web.addJavascriptInterface(new InnabNative(), "InnabNative");

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                WebView w = getBridge().getWebView();
                if (w != null && w.canGoBack()) {
                    w.goBack();
                } else {
                    moveTaskToBack(true);
                }
            }
        });
    }

    private static String safeName(String name) {
        String n = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (n.isEmpty() || n.startsWith(".")) n = "fayl" + n;
        return n.length() > 120 ? n.substring(n.length() - 120) : n;
    }

    private static String mimeOf(String name, String given) {
        if (given != null && !given.isEmpty() && !"application/octet-stream".equals(given)) return given;
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase());
            if (m != null) return m;
        }
        return "application/octet-stream";
    }

    private void toast(final String text) {
        runOnUiThread(() -> Toast.makeText(MainActivity.this, text, Toast.LENGTH_LONG).show());
    }

    private void printWebView(WebView view, String title) {
        PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
        if (pm == null) return;
        String t = (title == null || title.isEmpty()) ? "İnnab Excel" : title;
        pm.print(t, view.createPrintDocumentAdapter(t), new PrintAttributes.Builder().build());
    }

    private class InnabNative {

        /** Faylı "Yükləmələr" qovluğuna yazır və uyğun proqramla açmağa çalışır. */
        @JavascriptInterface
        public boolean saveFile(String name, String base64, String mime) {
            try {
                String fname = safeName(name);
                String type = mimeOf(fname, mime);
                byte[] data = Base64.decode(base64, Base64.DEFAULT);
                Uri uri;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fname);
                    cv.put(MediaStore.MediaColumns.MIME_TYPE, type);
                    cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) throw new Exception("insert");
                    try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                        if (os == null) throw new Exception("stream");
                        os.write(data);
                    }
                } else {
                    File dir = new File(getCacheDir(), "yukle");
                    if (!dir.exists() && !dir.mkdirs()) throw new Exception("mkdir");
                    File f = new File(dir, fname);
                    try (FileOutputStream os = new FileOutputStream(f)) {
                        os.write(data);
                    }
                    uri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", f);
                }
                final Uri openUri = uri;
                runOnUiThread(() -> {
                    Intent view = new Intent(Intent.ACTION_VIEW);
                    view.setDataAndType(openUri, type);
                    view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(view);
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(
                            MainActivity.this,
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                                ? "Fayl \"Yükləmələr\" qovluğuna yazıldı: " + fname
                                : "Faylı açmaq üçün proqram tapılmadı: " + fname,
                            Toast.LENGTH_LONG
                        ).show();
                    }
                });
                return true;
            } catch (Exception e) {
                toast("Faylı saxlamaq alınmadı");
                return false;
            }
        }

        /** Hazırkı səhifəni çap edir (və ya PDF kimi saxlayır). */
        @JavascriptInterface
        public void print(final String title) {
            runOnUiThread(() -> printWebView(getBridge().getWebView(), title));
        }

        /** Verilən HTML-i (məs. sertifikat) ayrıca çap edir. */
        @JavascriptInterface
        public void printHtml(final String title, final String html) {
            runOnUiThread(() -> {
                printView = new WebView(MainActivity.this);
                printView.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String url) {
                        printWebView(view, title);
                    }
                });
                printView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
            });
        }
    }
}
