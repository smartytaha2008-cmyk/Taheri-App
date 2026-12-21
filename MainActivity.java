package com.taheritradelink.billing;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.core.content.FileProvider;

import com.getcapacitor.BridgeActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends BridgeActivity {

    @Override
    public void onStart() {
        super.onStart();
        try {
            WebView wv = getBridge().getWebView();
            WebSettings s = wv.getSettings();
            s.setSupportZoom(true);
            s.setBuiltInZoomControls(true);
            s.setDisplayZoomControls(false);
            wv.addJavascriptInterface(new TTLNative(), "TTLNative");
        } catch (Exception e) {
            // ignore
        }
    }

    private File writeCache(String base64, String filename) throws Exception {
        File dir = new File(getCacheDir(), "share");
        dir.mkdirs();
        String safe = filename.replaceAll("[^A-Za-z0-9._-]", "_");
        if (!safe.toLowerCase().endsWith(".pdf")) safe = safe + ".pdf";
        File f = new File(dir, safe);
        FileOutputStream o = new FileOutputStream(f);
        o.write(Base64.decode(base64, Base64.DEFAULT));
        o.close();
        return f;
    }

    public class TTLNative {

        // mode: "whatsapp" (open the party's WhatsApp chat with the file), "share" (phone share window), "view" (open in a PDF viewer)
        @JavascriptInterface
        public String shareFile(String base64, String filename, String mime, final String phone, final String text, final String mode) {
            try {
                File f = writeCache(base64, filename);
                final Uri uri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", f);
                final String type = (mime == null || mime.length() == 0) ? "application/pdf" : mime;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if ("view".equals(mode)) {
                                Intent v = new Intent(Intent.ACTION_VIEW);
                                v.setDataAndType(uri, type);
                                v.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(Intent.createChooser(v, "Open PDF"));
                                return;
                            }
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType(type);
                            i.putExtra(Intent.EXTRA_STREAM, uri);
                            if (text != null && text.length() > 0) i.putExtra(Intent.EXTRA_TEXT, text);
                            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            if ("whatsapp".equals(mode)) {
                                String[] pkgs = new String[]{"com.whatsapp", "com.whatsapp.w4b"};
                                for (String pkg : pkgs) {
                                    try {
                                        Intent w = new Intent(i);
                                        w.setPackage(pkg);
                                        if (phone != null && phone.length() > 0) {
                                            w.putExtra("jid", phone + "@s.whatsapp.net");
                                        }
                                        startActivity(w);
                                        return;
                                    } catch (Exception notThere) {
                                        // try the next one
                                    }
                                }
                            }
                            startActivity(Intent.createChooser(i, "Share bill"));
                        } catch (Exception e) {
                            // nothing more to do
                        }
                    }
                });
                return "ok";
            } catch (Exception e) {
                return "error: " + e.getMessage();
            }
        }

        // Saves the PDF in the phone's Downloads > Taheri Billing folder
        @JavascriptInterface
        public String saveToDownloads(String base64, String filename) {
            try {
                String safe = filename.replaceAll("[\\\\/:*?\"<>|]", "_");
                if (!safe.toLowerCase().endsWith(".pdf")) safe = safe + ".pdf";
                byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, safe);
                    cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
                    cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Taheri Billing");
                    Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (u == null) return "error: could not create the file";
                    OutputStream os = getContentResolver().openOutputStream(u);
                    os.write(bytes);
                    os.close();
                    return "ok:Download/Taheri Billing/" + safe;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Taheri Billing");
                    dir.mkdirs();
                    File f = new File(dir, safe);
                    FileOutputStream o = new FileOutputStream(f);
                    o.write(bytes);
                    o.close();
                    return "ok:" + f.getAbsolutePath();
                }
            } catch (Exception e) {
                return "error: " + e.getMessage();
            }
        }

        // Opens the phone's print window for the PDF
        @JavascriptInterface
        public String printPdf(String base64, final String name) {
            try {
                final File f = writeCache(base64, "print-" + name);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                            pm.print("Bill " + name, new PrintDocumentAdapter() {
                                @Override
                                public void onLayout(PrintAttributes oldAttributes, PrintAttributes newAttributes, CancellationSignal cancellationSignal, LayoutResultCallback callback, Bundle extras) {
                                    if (cancellationSignal.isCanceled()) {
                                        callback.onLayoutCancelled();
                                        return;
                                    }
                                    PrintDocumentInfo info = new PrintDocumentInfo.Builder("bill-" + name + ".pdf")
                                            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                                            .build();
                                    callback.onLayoutFinished(info, true);
                                }

                                @Override
                                public void onWrite(PageRange[] pages, ParcelFileDescriptor destination, CancellationSignal cancellationSignal, WriteResultCallback callback) {
                                    try {
                                        FileInputStream in = new FileInputStream(f);
                                        FileOutputStream out = new FileOutputStream(destination.getFileDescriptor());
                                        byte[] buf = new byte[16384];
                                        int n;
                                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                                        in.close();
                                        out.close();
                                        callback.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
                                    } catch (Exception e) {
                                        callback.onWriteFailed(e.getMessage());
                                    }
                                }
                            }, null);
                        } catch (Exception e) {
                            // nothing more to do
                        }
                    }
                });
                return "ok";
            } catch (Exception e) {
                return "error: " + e.getMessage();
            }
        }
    }
}
