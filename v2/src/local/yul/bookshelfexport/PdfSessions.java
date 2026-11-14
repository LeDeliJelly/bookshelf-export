package local.yul.bookshelfexport;

import java.io.IOException;
import java.util.*;

/** Associates live PDF inputs with books as the reader opens and closes them. */
final class PdfSessions {
  private static final Map<String, long[]> books = new HashMap<String, long[]>();
  private static String opening = "";
  private static Set<String> before = new HashSet<String>();

  private static String token(long[] input) {
    return input[1] + ":" + input[2];
  }

  private static List<long[]> inputs() {
    long[] flat = NativeExporter.listPdfs();
    List<long[]> result = new ArrayList<long[]>();
    if (flat != null)
      for (int index = 0; index + 2 < flat.length; index += 3)
        result.add(new long[] {flat[index], flat[index + 1], flat[index + 2]});
    return result;
  }

  static synchronized void begin(String id) {
    if (id.equals(opening))
      return;
    before = new HashSet<String>();
    for (long[] input : inputs()) before.add(token(input));
    opening = id;
  }

  static synchronized long[] select(String id) throws IOException {
    List<long[]> live = inputs();
    long[] known = books.get(id);
    if (known != null)
      for (long[] input : live)
        if (token(input).equals(token(known)))
          return input;
    Set<String> otherBooks = new HashSet<String>();
    for (Map.Entry<String, long[]> entry : books.entrySet())
      if (!entry.getKey().equals(id))
        otherBooks.add(token(entry.getValue()));
    List<long[]> unassigned = new ArrayList<long[]>();
    List<long[]> newlyOpened = new ArrayList<long[]>();
    for (long[] input : live)
      if (!otherBooks.contains(token(input))) {
        unassigned.add(input);
        if (id.equals(opening) && !before.contains(token(input)))
          newlyOpened.add(input);
      }
    List<long[]> matches = newlyOpened.isEmpty() ? unassigned : newlyOpened;
    if (matches.size() != 1)
      throw new IOException(
          "The PDF isn't ready to export. Return to the library, reopen this book, and try again.");
    long[] selected = matches.get(0);
    books.put(id, selected);
    return selected;
  }

  static long[] await(String id, ExportController.Progress progress) throws Exception {
    long deadline = android.os.SystemClock.elapsedRealtime() + 25000;
    IOException last = null;
    while (android.os.SystemClock.elapsedRealtime() < deadline) {
      if (progress.cancelled())
        throw new IOException("Cancelled");
      try {
        return select(id);
      } catch (IOException loading) {
        last = loading;
      }
      progress.update("Waiting for the PDF reader…", 0);
      Thread.sleep(400);
    }
    throw last == null ? new IOException("The PDF reader could not finish opening this book")
                       : last;
  }

  static synchronized void remember(String id) {
    try {
      select(id);
    } catch (Exception ignored) {
    }
  }
}
