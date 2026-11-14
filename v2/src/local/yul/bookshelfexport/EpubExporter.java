package local.yul.bookshelfexport;
import android.app.Activity;
import android.os.*;
import android.webkit.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import javax.xml.parsers.*;
import org.json.*;
import org.w3c.dom.*;

final class EpubExporter {
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final int MAX_RESOURCE = 64 * 1024 * 1024;
  private static class Package {
    URI base;
    String path;
    byte[] opf, container;
    Document xml;
  }
  private static boolean local(URI u) {
    String h = u.getHost();
    return "http".equals(u.getScheme())
        && ("127.0.0.1".equals(h) || "localhost".equals(h) || "::1".equals(h)
            || "[::1]".equals(h));
  }
  static byte[] get(URI uri, int timeout, ExportController.Progress p) throws Exception {
    if (!local(uri))
      throw new IOException("Book resources must be read from the local reader");
    if (p.cancelled())
      throw new IOException("Cancelled");
    URI loopback =
        new URI("http", null, "127.0.0.1", uri.getPort(), uri.getPath(), uri.getQuery(), null);
    HttpURLConnection c = (HttpURLConnection) loopback.toURL().openConnection(Proxy.NO_PROXY);
    c.setRequestProperty("Connection", "close");
    c.setRequestProperty("Accept-Encoding", "identity");
    c.setConnectTimeout(timeout);
    c.setReadTimeout(timeout);
    c.setInstanceFollowRedirects(false);
    try {
      int status = c.getResponseCode();
      if (status != 200)
        throw new IOException("Book resource returned " + status);
      if (c.getContentLengthLong() > MAX_RESOURCE)
        throw new IOException("Book resource is too large");
      InputStream in = c.getInputStream();
      try {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[32768];
        int n;
        while ((n = in.read(b)) >= 0) {
          if (p.cancelled())
            throw new IOException("Cancelled");
          out.write(b, 0, n);
          if (out.size() > MAX_RESOURCE)
            throw new IOException("Book resource is too large");
        }
        return out.toByteArray();
      } finally {
        in.close();
      }
    } finally {
      c.disconnect();
    }
  }
  private static Document xml(byte[] b) throws Exception {
    return Xml.parse(b);
  }

  private static List<String> locations(final List<WebView> views) throws Exception {
    final List<String> urls = Collections.synchronizedList(new ArrayList<String>());
    final CountDownLatch latch = new CountDownLatch(views.size());
    MAIN.post(new Runnable() {
      public void run() {
        for (WebView view : views) {
          try {
            String u = view.getUrl();
            if (u == null || u.equals("about:blank")) {
              latch.countDown();
              continue;
            }
            urls.add(u);
            if (u.contains(".vbk/")) {
              latch.countDown();
              continue;
            }
            view.evaluateJavascript("(function(){var r=[];function "
                    + "visit(d,n){try{r.push(d.URL);r.push(d.baseURI);Array.from(d."
                    + "querySelectorAll('"
                    + "link[href]')).forEach(function(x){if(/opf|container|manifest/"
                    + "i.test(x.href))r.push(x.href)});if(n<3)Array.from(d.querySelectorAll('"
                    + "iframe'))."
                    + "forEach(function(f){r.push(f.src);if(f.contentDocument)visit(f."
                    + "contentDocument,"
                    + "n+1)})}catch(e){}}visit(document,0);return JSON.stringify(r)})()",
                new ValueCallback<String>() {
                  public void onReceiveValue(String value) {
                    try {
                      Object s = new JSONTokener(value).nextValue();
                      JSONArray a = new JSONArray(String.valueOf(s));
                      for (int i = 0; i < a.length(); i++) urls.add(a.getString(i));
                    } catch (Exception ignored) {
                    } finally {
                      latch.countDown();
                    }
                  }
                });
          } catch (Exception x) {
            latch.countDown();
          }
        }
      }
    });
    if (!latch.await(12, TimeUnit.SECONDS) && urls.isEmpty())
      throw new IOException("The EPUB reader is still loading");
    return urls;
  }
  private static Package discover(Activity activity, List<String> urls, String id,
      ExportController.Progress progress) throws Exception {
    LinkedHashSet<String> roots = new LinkedHashSet<String>();
    LinkedHashSet<String> direct = new LinkedHashSet<String>();
    for (String s : urls) try {
        URI u = new URI(s);
        if (!local(u))
          continue;
        u = new URI(u.getScheme(), null, u.getHost(), u.getPort(), u.getPath(), null, null);
        String path = u.getPath();
        if (path.endsWith(".opf"))
          direct.add(u.toString());
        String lower = path.toLowerCase(Locale.ROOT);
        for (String marker : new String[] {"/oebps/", "/ops/", "/epub/"}) {
          int at = lower.indexOf(marker);
          if (at >= 0)
            roots.add(new URI(u.getScheme(), null, u.getHost(), u.getPort(),
                path.substring(0, at + 1), null, null)
                    .toString());
        }
        URI directory = u.resolve(".");
        for (int n = 0; n < 5; n++) {
          roots.add(directory.toString());
          URI parent = directory.resolve("..");
          if (parent.equals(directory))
            break;
          directory = parent;
        }
      } catch (Exception ignored) {
      }
    if ((activity.getApplicationInfo().flags & 2) != 0) {
      JSONObject debug = new JSONObject();
      debug.put("urls", new JSONArray(urls));
      debug.put("roots", new JSONArray(roots));
      FileOutputStream log =
          new FileOutputStream(new File(activity.getFilesDir(), "epub-discovery.json"));
      log.write(debug.toString(2).getBytes("UTF-8"));
      log.close();
    }
    for (String root : roots) {
      if (progress.cancelled())
        throw new IOException("Cancelled");
      try {
        URI base = new URI(root);
        byte[] container = get(base.resolve("META-INF/container.xml"), 1200, progress);
        Document d = xml(container);
        NodeList nodes = d.getElementsByTagNameNS("*", "rootfile");
        if (nodes.getLength() == 0)
          continue;
        String path = ((Element) nodes.item(0)).getAttribute("full-path");
        if (!safe(path))
          continue;
        byte[] opf = get(base.resolve(path), 4000, progress);
        Document doc = xml(opf);
        if (!"package".equals(doc.getDocumentElement().getLocalName()))
          continue;
        Package p = new Package();
        p.base = base;
        p.path = path;
        p.container = container;
        p.opf = opf;
        p.xml = doc;
        return p;
      } catch (Exception ignored) {
      }
    }
    for (String root : roots)
      for (String candidate : new String[] {"OEBPS/content.opf", "OEBPS/package.opf",
               "OEBPS/" + id + ".opf", "content.opf", "package.opf"})
        direct.add(new URI(root).resolve(candidate).toString());
    int tries = 0;
    for (String s : direct) {
      if (progress.cancelled())
        throw new IOException("Cancelled");
      if (++tries > 60)
        break;
      try {
        URI u = new URI(s);
        byte[] opf = get(u, 1000, progress);
        Document doc = xml(opf);
        if (!"package".equals(doc.getDocumentElement().getLocalName()))
          continue;
        Package p = new Package();
        p.base = u.resolve(".");
        p.path = new File(u.getPath()).getName();
        p.opf = opf;
        p.xml = doc;
        p.container = ("<?xml version=\"1.0\"?><container version=\"1.0\" "
            + "xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><"
            + "rootfile full-path=\"" + p.path
            + "\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>")
                          .getBytes("UTF-8");
        return p;
      } catch (Exception ignored) {
      }
    }
    for (String root : roots)
      for (String candidate : new String[] {"OEBPS/toc.ncx", "toc.ncx"}) {
        if (progress.cancelled())
          throw new IOException("Cancelled");
        try {
          URI base = new URI(root);
          byte[] data = get(base.resolve(candidate), 2000, progress);
          Document doc = xml(data);
          if (!"ncx".equals(doc.getDocumentElement().getLocalName()))
            continue;
          Package p = new Package();
          p.base = base;
          p.path = candidate;
          p.opf = data;
          p.xml = doc;
          return p;
        } catch (Exception ignored) {
        }
      }
    throw new IOException(
        "The reader has not exposed this EPUB's package yet. Reopen the book and try again.");
  }
  static boolean safe(String path) {
    return path != null && !path.isEmpty() && !path.startsWith("/") && !path.contains("\\")
        && !path.matches(".*(^|/)\\.\\.(/|$).*") && !path.contains(":") && path.indexOf(0) < 0;
  }
  static void add(ZipOutputStream z, String path, byte[] b, boolean stored) throws Exception {
    if (!safe(path))
      throw new IOException("Invalid EPUB resource path");
    ZipEntry e = new ZipEntry(path);
    if (stored) {
      CRC32 crc = new CRC32();
      crc.update(b);
      e.setMethod(ZipEntry.STORED);
      e.setSize(b.length);
      e.setCompressedSize(b.length);
      e.setCrc(crc.getValue());
    }
    z.putNextEntry(e);
    z.write(b);
    z.closeEntry();
  }
  private static List<WebView> currentViews(final Activity activity) throws Exception {
    final List<WebView> result = new ArrayList<WebView>();
    final CountDownLatch ready = new CountDownLatch(1);
    MAIN.post(new Runnable() {
      public void run() {
        try {
          ExportController.collect(
              activity.findViewById(android.R.id.content), result, new ArrayList<Long>());
        } finally {
          ready.countDown();
        }
      }
    });
    if (!ready.await(8, TimeUnit.SECONDS))
      throw new IOException("The reader is busy opening the book");
    return result;
  }

  static void export(Activity activity, Object book, File destination,
      final ExportController.Progress progress) throws Exception {
    String id = String.valueOf(Reflect.call(book, "getIdentifier"));
    Package pack = null;
    Exception lastFailure = null;
    long deadline = SystemClock.elapsedRealtime() + 25000;
    while (pack == null && SystemClock.elapsedRealtime() < deadline) {
      if (progress.cancelled())
        throw new IOException("Cancelled");
      progress.update("Waiting for the EPUB reader…", 1);
      try {
        List<WebView> views = currentViews(activity);
        if (!views.isEmpty())
          pack = discover(activity, locations(views), id, progress);
      } catch (Exception failure) {
        lastFailure = failure;
      }
      if (pack == null)
        Thread.sleep(400);
    }
    if (pack == null)
      throw new IOException(
          "The EPUB reader could not finish opening this book. Please reopen it and try again.",
          lastFailure);
    if ("ncx".equals(pack.xml.getDocumentElement().getLocalName())) {
      EpubRebuilder.export(pack.base, pack.path, pack.opf, book, destination, progress);
      return;
    }
    LinkedHashMap<String, URI> files = new LinkedHashMap<String, URI>();
    URI opf = new URI(pack.path);
    NodeList items = pack.xml.getElementsByTagNameNS("*", "item");
    for (int i = 0; i < items.getLength(); i++) {
      Element e = (Element) items.item(i);
      String href = e.getAttribute("href");
      URI relative = new URI(href);
      if (relative.isAbsolute())
        continue;
      URI path = opf.resolve(relative).normalize();
      String name = URLDecoder.decode(path.getRawPath(), "UTF-8");
      if (!safe(name))
        throw new IOException("Invalid EPUB manifest entry");
      files.put(name, pack.base.resolve(path));
    }
    if (files.isEmpty())
      throw new IOException("EPUB manifest contains no resources");
    final List<Map.Entry<String, URI>> entries =
        new ArrayList<Map.Entry<String, URI>>(files.entrySet());
    ExecutorService pool = Executors.newFixedThreadPool(2);
    ArrayDeque<Future<byte[]>> pending = new ArrayDeque<Future<byte[]>>();
    ZipOutputStream out =
        new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(destination)));
    out.setLevel(6);
    try {
      add(out, "mimetype", "application/epub+zip".getBytes("US-ASCII"), true);
      add(out, "META-INF/container.xml", pack.container, false);
      add(out, pack.path, pack.opf, false);
      int next = 0;
      for (int i = 0; i < entries.size(); i++) {
        while (next < entries.size() && pending.size() < 4) {
          final URI url = entries.get(next++).getValue();
          pending.add(pool.submit(new Callable<byte[]>() {
            public byte[] call() throws Exception {
              return get(url, 12000, progress);
            }
          }));
        }
        if (progress.cancelled())
          throw new IOException("Cancelled");
        byte[] data = pending.remove().get();
        String name = entries.get(i).getKey();
        if (name.matches("(?i).+\\.(xhtml|html|htm)$"))
          data = EpubRebuilder.cleanReaderMarkup(new String(data, "UTF-8")).getBytes("UTF-8");
        add(out, name, data, name.matches("(?i).+\\.(jpe?g|png|gif|webp|mp[34]|woff2?)$"));
        progress.update("Saving EPUB resources " + (i + 1) + " / " + entries.size(),
            2 + (i + 1) * 88 / entries.size());
      }
    } finally {
      pool.shutdownNow();
      out.close();
    }
    ZipFile check = new ZipFile(destination);
    try {
      for (String name : files.keySet())
        if (check.getEntry(name) == null)
          throw new IOException("EPUB export is incomplete");
    } finally {
      check.close();
    }
  }
}
