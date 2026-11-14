package local.yul.bookshelfexport;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.xml.parsers.*;
import org.json.*;
import org.w3c.dom.*;

public final class ExportController {
  private static final int BUTTON = 0x74550a21;
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final AtomicBoolean BUSY = new AtomicBoolean();
  private static WeakReference<Activity> current = new WeakReference<Activity>(null);
  private static Object book;
  private static String pending = "";
  private static long pendingAt;
  private static volatile boolean cancel;
  private static boolean binaryVerified;
  private static final String LEARNKIT_SHA =
      "42e88d304823c743115374463e0a4cdd8965c4adba037a458e0307452cb748ff";
  public interface Progress {
    void update(String label, int percent);
    boolean cancelled();
  }
  public static synchronized void request(String title) {
    pending = title;
    pendingAt = SystemClock.elapsedRealtime();
  }
  public static synchronized void clearRequest() {
    pending = "";
  }
  public static void install(Activity a) {
    current = new WeakReference<Activity>(a);
    MAIN.postDelayed(new Runnable() {
      public void run() {
        refresh();
      }
    }, 700);
  }
  public static void onBook(View v, Object b) {
    if (BUSY.get()) {
      cancel = true;
      try {
        NativeExporter.cancel();
      } catch (Throwable ignored) {
      }
    }
    book = b;
    Context c = v.getContext();
    while (c instanceof ContextWrapper && !(c instanceof Activity))
      c = ((ContextWrapper) c).getBaseContext();
    if (c instanceof Activity)
      current = new WeakReference<Activity>((Activity) c);
    try {
      Activity activity = current.get();
      if (activity != null && "pdf".equals(format(source(activity, identifier()))))
        PdfSessions.begin(identifier());
    } catch (Exception ignored) {
    }
    MAIN.postDelayed(new Runnable() {
      public void run() {
        refresh();
        maybePending();
        Activity active = current.get();
        if (active != null && (active.getApplicationInfo().flags & 2) != 0)
          inspect();
      }
    }, 1800);
  }
  public static void readerPaused(Activity activity) {
    if (activity != current.get() || BUSY.get() || book == null)
      return;
    try {
      String id = identifier();
      if ("pdf".equals(format(source(activity, id))))
        PdfSessions.remember(id);
    } catch (Exception ignored) {
    }
  }
  private static String text(Object o, String method) throws Exception {
    return String.valueOf(Reflect.call(o, method));
  }
  private static String identifier() throws Exception {
    return text(book, "getIdentifier");
  }
  private static String title() throws Exception {
    return text(Reflect.call(book, "getMetadata"), "getTitle");
  }
  private static String plain(String t) {
    return t.toLowerCase(Locale.ROOT)
        .replaceAll(",?\\s*\\d+(st|nd|rd|th)?\\s+edition.*$", "")
        .replaceAll("[^a-z0-9]", "");
  }
  private static void maybePending() {
    if (pending.isEmpty() || SystemClock.elapsedRealtime() - pendingAt > 300000)
      return;
    try {
      if (plain(title()).equals(plain(pending))) {
        clearRequest();
        start();
      }
    } catch (Exception ignored) {
    }
  }
  static Element header(File file) throws Exception {
    try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
      if (input.length() < 16)
        throw new IOException("Book download is incomplete");
      input.seek(input.length() - 16);
      int length = input.readInt();
      byte[] trailer = new byte[12];
      input.readFully(trailer);
      if (!"<?vstimeta?>".equals(new String(trailer, "US-ASCII")) || length < 1
          || length > 4194304 || length > input.length() - 16)
        throw new IOException("Book download is incomplete");
      byte[] xml = new byte[length];
      input.seek(input.length() - 16 - length);
      input.readFully(xml);
      return Xml.parse(xml).getDocumentElement();
    }
  }
  static String format(File file) throws Exception {
    String kind = header(file).getAttribute("format");
    return kind.equals("pdfbook") ? "pdf" : kind.equals("epubbook") ? "epub" : kind;
  }
  static File source(Context c, String id) {
    return new File(c.getExternalFilesDir(null), "ISBN/" + id + ".vbk");
  }
  static String knownFormat(Context c, String title) {
    File dir = new File(c.getExternalFilesDir(null), "ISBN");
    File[] files = dir.listFiles();
    if (files == null)
      return null;
    for (File f : files) try {
        Element metadata = header(f);
        Element bookInfo = (Element) metadata.getElementsByTagName("bookInfo").item(0);
        if (bookInfo != null && plain(bookInfo.getAttribute("title")).equals(plain(title)))
          return format(f);
      } catch (Exception ignored) {
      }

    return null;
  }
  private static void refresh() {
    final Activity a = current.get();
    if (a == null || a.isFinishing() || book == null)
      return;
    try {
      FrameLayout root = (FrameLayout) a.findViewById(android.R.id.content);
      Button b = root.findViewById(BUTTON);
      if (b == null) {
        b = new Button(a);
        b.setId(BUTTON);
        b.setText("Download original");
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xff006f91);
        bg.setCornerRadius(dp(a, 24));
        b.setBackground(bg);
        FrameLayout.LayoutParams lp =
            new FrameLayout.LayoutParams(-2, dp(a, 46), Gravity.END | Gravity.BOTTOM);
        lp.setMargins(dp(a, 12), 0, dp(a, 16), dp(a, 86));
        root.addView(b, lp);
        b.setPadding(dp(a, 17), 0, dp(a, 17), 0);
        b.setOnClickListener(new View.OnClickListener() {
          public void onClick(View v) {
            start();
          }
        });
      }
      String f = source(a, identifier()).isFile() ? format(source(a, identifier())) : null;
      b.setText(f == null ? "Download original" : "Download " + f.toUpperCase());
      b.setContentDescription(b.getText() + " for " + title());
      b.setEnabled(!BUSY.get());
    } catch (Exception ignored) {
    }
  }
  private static int dp(Context c, int v) {
    return (int) (v * c.getResources().getDisplayMetrics().density + .5f);
  }
  static void collect(View v, List<WebView> web, List<Long> refs) {
    if (v == null)
      return;
    if (v instanceof WebView && v.getClass().getName().contains("EPUBPageView"))
      web.add((WebView) v);
    for (String name :
        new String[] {"mPageViewController", "mBookViewController", "mReaderViewController"}) {
      Object o = Reflect.field(v, name);
      long p = Reflect.nativeRef(o);
      if (p != 0)
        refs.add(p);
      if (o != null)
        try {
          Object controller = Reflect.call(o, "getBookViewController");
          p = Reflect.nativeRef(controller);
          if (p != 0)
            refs.add(p);
        } catch (Exception ignored) {
        }
    }
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), web, refs);
    }
  }
  private static void verifyBinary(Context c) throws Exception {
    if (binaryVerified)
      return;
    MessageDigest d = MessageDigest.getInstance("SHA-256");
    FileInputStream in =
        new FileInputStream(new File(c.getApplicationInfo().nativeLibraryDir, "libLearnKit.so"));
    try {
      byte[] buf = new byte[262144];
      int n;
      while ((n = in.read(buf)) > 0) d.update(buf, 0, n);
    } finally {
      in.close();
    }
    StringBuilder h = new StringBuilder();
    for (byte x : d.digest()) h.append(String.format("%02x", x & 255));
    if (!LEARNKIT_SHA.equals(h.toString()))
      throw new IOException("This reader version is not supported for export");
    binaryVerified = true;
  }
  public static void start() {
    final Activity a = current.get();
    final Object selected = book;
    if (a == null || selected == null || !BUSY.compareAndSet(false, true))
      return;
    cancel = false;
    refresh();
    final ProgressDialog dialog = new ProgressDialog(a);
    dialog.setTitle("Download original");
    dialog.setMessage("Preparing book…");
    dialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
    dialog.setMax(100);
    dialog.setCancelable(false);
    dialog.setButton(
        DialogInterface.BUTTON_NEGATIVE, "Cancel", (DialogInterface.OnClickListener) null);
    dialog.show();
    dialog.getButton(DialogInterface.BUTTON_NEGATIVE)
        .setOnClickListener(new View.OnClickListener() {
          public void onClick(View view) {
            cancel = true;
            dialog.setMessage("Cancelling…");
            view.setEnabled(false);
            try {
              NativeExporter.cancel();
            } catch (Throwable ignored) {
            }
          }
        });
    a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    final Progress progress = new Progress() {
      private long lastUpdate;
      public boolean cancelled() {
        return cancel;
      }
      public synchronized void update(final String label, final int percent) {
        long now = SystemClock.elapsedRealtime();
        if (cancel || (percent < 95 && now - lastUpdate < 150))
          return;
        lastUpdate = now;
        MAIN.post(new Runnable() {
          public void run() {
            if (!a.isFinishing()) {
              dialog.setMessage(label);
              dialog.setProgress(Math.max(0, Math.min(percent, 100)));
            }
          }
        });
      }
    };
    new Thread(new Runnable() {
      public void run() {
        File tmp = null;
        Uri uri = null;
        try {
          String id = text(selected, "getIdentifier");
          String name = text(Reflect.call(selected, "getMetadata"), "getTitle");
          File input = source(a, id);
          if (!input.isFile() || !Boolean.TRUE.equals(Reflect.call(selected, "isOnDevice")))
            throw new IOException("Finish downloading this book in Bookshelf first");
          String kind = format(input);
          tmp = new File(a.getCacheDir(), "export-" + id + "." + kind + ".partial");
          if (kind.equals("pdf")) {
            verifyBinary(a);
            long[] handle = PdfSessions.await(id, progress);
            if ((a.getApplicationInfo().flags & 2) != 0) {
              FileOutputStream diag =
                  new FileOutputStream(new File(a.getFilesDir(), "pdf-diagnostics.json"));
              diag.write(Arrays.toString(NativeExporter.diagnostics()).getBytes("UTF-8"));
              diag.close();
            }
            if (handle == null)
              throw new IOException(
                  "The PDF reader is still loading. Close and reopen the book, then try again.");
            if (cancel)
              throw new IOException("Cancelled");
            final long size = handle[1];
            final AtomicBoolean writing = new AtomicBoolean(true);
            Thread meter = new Thread(new Runnable() {
              public void run() {
                while (writing.get()) {
                  progress.update(
                      "Saving original PDF…", (int) (NativeExporter.progress() * 90 / size));
                  try {
                    Thread.sleep(300);
                  } catch (InterruptedException x) {
                    return;
                  }
                }
              }
            }, "PDF progress");
            meter.start();
            int result;
            try {
              result = NativeExporter.savePdf(handle[0], size, tmp.getAbsolutePath());
            } finally {
              writing.set(false);
              meter.interrupt();
            }
            if (result != 0)
              throw new IOException(cancel ? "Cancelled" : "PDF export failed (" + result + ")");
          } else if (kind.equals("epub")) {
            EpubExporter.export(a, selected, tmp, progress);
          } else
            throw new IOException("This book uses a format that is not supported yet: " + kind);
          if (cancel)
            throw new IOException("Cancelled");
          progress.update("Saving to Downloads…", 95);
          ContentValues values = new ContentValues();
          values.put(MediaStore.Downloads.DISPLAY_NAME,
              name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_") + "." + kind);
          values.put(MediaStore.Downloads.MIME_TYPE,
              kind.equals("pdf") ? "application/pdf" : "application/epub+zip");
          values.put(MediaStore.Downloads.RELATIVE_PATH, "Download/Bookshelf Export");
          values.put(MediaStore.Downloads.IS_PENDING, 1);
          uri = a.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
          if (uri == null)
            throw new IOException("Could not create the download");
          InputStream in = new FileInputStream(tmp);
          OutputStream out = a.getContentResolver().openOutputStream(uri);
          try {
            byte[] buf = new byte[262144];
            int n;
            while ((n = in.read(buf)) >= 0) {
              if (cancel)
                throw new IOException("Cancelled");
              out.write(buf, 0, n);
            }
          } finally {
            in.close();
            out.close();
          }
          ContentValues done = new ContentValues();
          done.put(MediaStore.Downloads.IS_PENDING, 0);
          a.getContentResolver().update(uri, done, null, null);
          final Uri ready = uri;
          final String mime = kind.equals("pdf") ? "application/pdf" : "application/epub+zip";
          uri = null;
          MAIN.post(new Runnable() {
            public void run() {
              if (!a.isFinishing())
                new AlertDialog.Builder(a)
                    .setTitle("Book downloaded")
                    .setMessage("Saved to Downloads / Bookshelf Export")
                    .setPositiveButton("Open",
                        new DialogInterface.OnClickListener() {
                          public void onClick(DialogInterface d, int w) {
                            try {
                              a.startActivity(new Intent(Intent.ACTION_VIEW)
                                      .setDataAndType(ready, mime)
                                      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                            } catch (Exception x) {
                              Toast
                                  .makeText(a,
                                      "Saved. Install a reader for this file format to open it.",
                                      Toast.LENGTH_LONG)
                                  .show();
                            }
                          }
                        })
                    .setNegativeButton("Done", null)
                    .show();
            }
          });
        } catch (final Throwable error) {
          if (uri != null)
            a.getContentResolver().delete(uri, null, null);
          MAIN.post(new Runnable() {
            public void run() {
              if (!a.isFinishing())
                new AlertDialog.Builder(a)
                    .setTitle(cancel ? "Download cancelled" : "Could not export book")
                    .setMessage(error.getMessage() == null ? error.toString() : error.getMessage())
                    .setPositiveButton("OK", null)
                    .show();
            }
          });
        } finally {
          if (tmp != null)
            tmp.delete();
          BUSY.set(false);
          MAIN.post(new Runnable() {
            public void run() {
              if (!a.isFinishing()) {
                dialog.dismiss();
                a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                refresh();
              }
            }
          });
        }
      }
    }, "Original book export").start();
  }
  private static void inspect() {
    final Activity a = current.get();
    if (a == null || book == null)
      return;
    try {
      final JSONObject info = new JSONObject();
      info.put("id", identifier());
      info.put("title", title());
      info.put("kind", format(source(a, identifier())));
      List<Long> roots = new ArrayList<Long>();
      final List<WebView> views = new ArrayList<WebView>();
      collect(a.findViewById(android.R.id.content), views, roots);
      JSONArray nativeRoots = new JSONArray();
      for (Long r : roots) nativeRoots.put(r);
      info.put("roots", nativeRoots);
      JSONArray urls = new JSONArray();
      for (WebView w : views) urls.put(w.getUrl());
      info.put("urls", urls);
      FileOutputStream out = new FileOutputStream(new File(a.getFilesDir(), "export-inspect.json"));
      out.write(info.toString(2).getBytes("UTF-8"));
      out.close();
    } catch (Exception ignored) {
    }
  }
}
