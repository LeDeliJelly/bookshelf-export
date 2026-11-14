package local.yul.bookshelfexport;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import java.util.zip.*;
import org.w3c.dom.*;

/** Packages the reader's NCX and linked publication resources when OPF is absent. */
final class EpubRebuilder {
  private static final Pattern ATTRIBUTE = Pattern.compile(
      "(?i)\\b(?:href|src|poster|data|xlink:href)\\s*=\\s*([\"'])(.*?)\\1", Pattern.DOTALL);
  private static final Pattern CSS_URL = Pattern.compile("(?i)url\\(\\s*([\"']?)(.*?)\\1\\s*\\)");
  private static final Pattern CSS_IMPORT = Pattern.compile("(?i)@import\\s+([\"'])(.*?)\\1");
  private static final Pattern MATH_ELEMENT =
      Pattern.compile("<(?:[A-Za-z_][A-Za-z0-9_.-]*:)?math(?:\\s|>)");
  private static final Pattern SVG_ELEMENT =
      Pattern.compile("<(?:[A-Za-z_][A-Za-z0-9_.-]*:)?svg(?:\\s|>)");
  private static final int WORKERS = 4;

  private static class Resource {
    String path;
    URI uri;
    Resource(String path, URI uri) {
      this.path = path;
      this.uri = uri;
    }
  }

  private static String mime(String path) {
    String extension = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    if (extension.equals("xhtml") || extension.equals("html") || extension.equals("htm"))
      return "application/xhtml+xml";
    if (extension.equals("css"))
      return "text/css";
    if (extension.equals("ncx"))
      return "application/x-dtbncx+xml";
    if (extension.equals("svg"))
      return "image/svg+xml";
    if (extension.equals("png"))
      return "image/png";
    if (extension.equals("jpg") || extension.equals("jpeg"))
      return "image/jpeg";
    if (extension.equals("gif"))
      return "image/gif";
    if (extension.equals("webp"))
      return "image/webp";
    if (extension.equals("ttf"))
      return "font/ttf";
    if (extension.equals("otf"))
      return "font/otf";
    if (extension.equals("woff"))
      return "font/woff";
    if (extension.equals("woff2"))
      return "font/woff2";
    if (extension.equals("js"))
      return "application/javascript";
    if (extension.equals("mp3"))
      return "audio/mpeg";
    if (extension.equals("mp4"))
      return "video/mp4";
    if (extension.equals("xml"))
      return "application/xml";
    return "application/octet-stream";
  }

  private static String escaped(String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
  }

  private static String entityText(String value) {
    return value.replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">");
  }

  private static void enqueue(URI base, URI current, String reference,
      LinkedHashMap<String, Resource> resources) throws Exception {
    reference = entityText(reference.trim());
    if (reference.isEmpty() || reference.startsWith("#") || reference.startsWith("data:"))
      return;
    URI resolved;
    try {
      resolved = current.resolve(new URI(reference.replace(" ", "%20"))).normalize();
    } catch (IllegalArgumentException error) {
      return;
    }
    if (!Objects.equals(base.getScheme(), resolved.getScheme())
        || !Objects.equals(base.getAuthority(), resolved.getAuthority()))
      return;
    String basePath = base.getPath();
    if (!resolved.getPath().startsWith(basePath))
      return;
    String path = resolved.getPath().substring(basePath.length());
    if (!EpubExporter.safe(path))
      throw new IOException("Invalid EPUB resource path");
    if (path.isEmpty())
      return;
    URI clean =
        new URI(resolved.getScheme(), resolved.getAuthority(), resolved.getPath(), null, null);
    if (!resources.containsKey(path))
      resources.put(path, new Resource(path, clean));
  }

  static String cleanReaderMarkup(String text) {
    text = text.replaceAll(
        "(?is)<script\\b[^>]*\\bsrc\\s*=\\s*(['\"])http://(?:localhost|127\\.0\\.0\\.1):[0-9]+/"
            + "[^'\"]+/package\\.zip/[^'\"]*\\1[^>]*>\\s*</script>",
        "");
    text = text.replaceAll("(?is)<script\\b[^>]*>\\s*(?:navigator\\.epubReadingSystem\\s*=\\s*new "
            + "VST\\.Reader|window\\.addEventListener\\('DOMContentLoaded').*?</script>",
        "");
    text = text.replaceAll(
        "(?is)<link\\b(?=[^>]*\\bid=['\"]vst-enhanced-formatting-[^'\"]*['\"])[^>]*?/?>", "");
    return text.replaceAll("(?is)<meta\\b(?=[^>]*\\bid=['\"]vst-meta-viewport['\"])[^>]*?/?>", "");
  }

  private static void links(URI base, Resource resource, byte[] data,
      LinkedHashMap<String, Resource> resources) throws Exception {
    String type = mime(resource.path);
    if (!(type.equals("application/xhtml+xml") || type.equals("image/svg+xml")
            || type.equals("text/css")))
      return;
    String text = new String(data, "UTF-8");
    text = text.replaceAll("(?s)<!--.*?-->", "");
    if (type.equals("text/css"))
      text = text.replaceAll("(?s)/\\*.*?\\*/", "");
    Matcher attribute = ATTRIBUTE.matcher(text);
    while (attribute.find()) enqueue(base, resource.uri, attribute.group(2), resources);
    Matcher css = CSS_URL.matcher(text);
    while (css.find()) enqueue(base, resource.uri, css.group(2), resources);
    Matcher imported = CSS_IMPORT.matcher(text);
    while (imported.find()) enqueue(base, resource.uri, imported.group(2), resources);
    Matcher srcset = Pattern.compile("(?is)\\bsrcset\\s*=\\s*(['\"])(.*?)\\1").matcher(text);
    while (srcset.find())
      for (String candidate : srcset.group(2).split(","))
        enqueue(base, resource.uri, candidate.trim().split("\\s+")[0], resources);
  }

  static void export(URI base, String ncxPath, byte[] ncx, Object book, File destination,
      final ExportController.Progress progress) throws Exception {
    Document navigation = Xml.parse(ncx);
    LinkedHashMap<String, Resource> resources = new LinkedHashMap<String, Resource>();
    enqueue(base, base, ncxPath, resources);
    LinkedHashSet<String> spine = new LinkedHashSet<String>();
    NodeList content = navigation.getElementsByTagNameNS("*", "content");
    URI ncxUri = base.resolve(ncxPath);
    for (int i = 0; i < content.getLength(); i++) {
      String reference = ((Element) content.item(i)).getAttribute("src");
      enqueue(base, ncxUri, reference, resources);
      URI path = ncxUri.resolve(reference).normalize();
      if (path.getPath().startsWith(base.getPath()))
        spine.add(path.getPath().substring(base.getPath().length()));
    }
    if (spine.isEmpty())
      throw new IOException("The EPUB navigation contains no chapters");
    ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
    ArrayDeque<Future<byte[]>> pending = new ArrayDeque<Future<byte[]>>();
    ArrayList<Resource> queue = new ArrayList<Resource>(resources.values());
    HashMap<String, Integer> properties = new HashMap<String, Integer>();
    ZipOutputStream zip =
        new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(destination)));
    zip.setLevel(6);
    try {
      EpubExporter.add(zip, "mimetype", "application/epub+zip".getBytes("US-ASCII"), true);
      int next = 0;
      for (int index = 0; index < queue.size(); index++) {
        while (next < queue.size() && pending.size() < WORKERS * 2) {
          final Resource resource = queue.get(next++);
          pending.add(pool.submit(new Callable<byte[]>() {
            public byte[] call() throws Exception {
              return EpubExporter.get(resource.uri, 15000, progress);
            }
          }));
        }
        if (progress.cancelled())
          throw new IOException("Cancelled");
        Resource resource = queue.get(index);
        byte[] data;
        try {
          data = pending.remove().get();
        } catch (ExecutionException error) {
          throw new IOException("Could not read EPUB resource " + resource.path, error.getCause());
        }
        String type = mime(resource.path);
        if (type.equals("application/xhtml+xml")) {
          String text = cleanReaderMarkup(new String(data, "UTF-8"));
          int flags = (MATH_ELEMENT.matcher(text).find() ? 1 : 0)
              | (SVG_ELEMENT.matcher(text).find() ? 2 : 0) | (text.contains("<script") ? 4 : 0);
          properties.put(resource.path, flags);
          data = text.getBytes("UTF-8");
        }
        int before = resources.size();
        links(base, resource, data, resources);
        if (resources.size() > before) {
          int known = queue.size();
          int position = 0;
          for (Resource discovered : resources.values())
            if (position++ >= known)
              queue.add(discovered);
        }
        EpubExporter.add(zip, resource.path, data,
            resource.path.matches("(?i).+\\.(jpe?g|png|gif|webp|mp[34]|woff2?)$"));
        progress.update("Saving EPUB resources " + (index + 1) + " / " + queue.size(),
            2 + (index + 1) * 88 / queue.size());
      }
      String id = String.valueOf(Reflect.call(book, "getIdentifier"));
      Object metadata = Reflect.call(book, "getMetadata");
      String title = String.valueOf(Reflect.call(metadata, "getTitle"));
      String author = String.valueOf(Reflect.call(metadata, "getAuthor"));
      String language = String.valueOf(Reflect.call(metadata, "getLanguage"));
      if (language.isEmpty() || language.equals("null"))
        language = "en";
      java.text.SimpleDateFormat modifiedFormat =
          new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
      modifiedFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
      StringBuilder opf = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><package "
          + "xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" "
          + "unique-identifier=\"book-id\"><metadata "
          + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"book-id\">");
      opf.append(escaped(id))
          .append("</dc:identifier><dc:title>")
          .append(escaped(title))
          .append("</dc:title><dc:creator>")
          .append(escaped(author))
          .append("</dc:creator><dc:language>")
          .append(escaped(language))
          .append("</dc:language><meta property=\"dcterms:modified\">")
          .append(modifiedFormat.format(new Date()))
          .append("</meta></metadata><manifest>");
      HashMap<String, String> identifiers = new HashMap<String, String>();
      for (int index = 0; index < queue.size(); index++) {
        Resource resource = queue.get(index);
        String itemId = "r" + index;
        identifiers.put(resource.path, itemId);
        String href = new URI(null, null, resource.path, null).toASCIIString();
        opf.append("<item id=\"")
            .append(itemId)
            .append("\" href=\"")
            .append(escaped(href))
            .append("\" media-type=\"")
            .append(mime(resource.path))
            .append("\"");
        int flags = properties.containsKey(resource.path) ? properties.get(resource.path) : 0;
        if (flags != 0)
          opf.append(" properties=\"")
              .append((flags & 1) != 0 ? "mathml " : "")
              .append((flags & 2) != 0 ? "svg " : "")
              .append((flags & 4) != 0 ? "scripted" : "")
              .append("\"");
        opf.append("/>");
      }
      String navPath = "export-navigation.xhtml";
      opf.append("<item id=\"export-nav\" href=\"")
          .append(navPath)
          .append("\" media-type=\"application/xhtml+xml\" properties=\"nav\"/></manifest><spine "
              + "toc=\"")
          .append(identifiers.get(ncxPath))
          .append("\">");
      for (String path : spine)
        opf.append("<itemref idref=\"").append(identifiers.get(path)).append("\"/>");
      opf.append("</spine></package>");
      StringBuilder nav = new StringBuilder(
          "<?xml version=\"1.0\" encoding=\"UTF-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\" "
          + "xmlns:epub=\"http://www.idpf.org/2007/ops\"><head><title>Contents</title></"
          + "head><body><nav epub:type=\"toc\"><h1>Contents</h1>");
      Element navMap = (Element) navigation.getElementsByTagNameNS("*", "navMap").item(0);
      navigationList(navMap, ncxUri, base, nav);
      nav.append("</nav></body></html>");
      EpubExporter.add(zip, navPath, nav.toString().getBytes("UTF-8"), false);
      EpubExporter.add(zip, "package.opf", opf.toString().getBytes("UTF-8"), false);
      EpubExporter.add(zip, "META-INF/container.xml",
          ("<?xml version=\"1.0\"?><container version=\"1.0\" "
              + "xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile "
              + "full-path=\"package.opf\" "
              + "media-type=\"application/oebps-package+xml\"/></rootfiles></container>")
              .getBytes("UTF-8"),
          false);
    } finally {
      pool.shutdownNow();
      zip.close();
    }
    ZipFile check = new ZipFile(destination);
    try {
      for (String path : resources.keySet())
        if (check.getEntry(path) == null)
          throw new IOException("EPUB export is incomplete");
    } finally {
      check.close();
    }
  }

  private static void navigationList(Element parent, URI ncx, URI base, StringBuilder output) {
    output.append("<ol>");
    for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (!(node instanceof Element) || !"navPoint".equals(node.getLocalName()))
        continue;
      Element point = (Element) node;
      Element content = null;
      String label = "";
      for (Node child = point.getFirstChild(); child != null; child = child.getNextSibling())
        if (child instanceof Element) {
          if ("content".equals(child.getLocalName()))
            content = (Element) child;
          if ("navLabel".equals(child.getLocalName()))
            label = child.getTextContent();
        }
      if (content == null)
        continue;
      URI target = ncx.resolve(content.getAttribute("src"));
      String reference = base.relativize(target).toASCIIString();
      output.append("<li><a href=\"")
          .append(escaped(reference))
          .append("\">")
          .append(escaped(label))
          .append("</a>");
      boolean children = false;
      for (Node child = point.getFirstChild(); child != null; child = child.getNextSibling())
        if ("navPoint".equals(child.getLocalName()))
          children = true;
      if (children)
        navigationList(point, ncx, base, output);
      output.append("</li>");
    }
    output.append("</ol>");
  }
}
