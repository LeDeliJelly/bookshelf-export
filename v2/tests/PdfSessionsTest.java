package local.yul.bookshelfexport;

/** Regression checks for cached PDFs being associated with the wrong book. */
public final class PdfSessionsTest {
  private static int checks;
  private static void expect(String book, long expected) throws Exception {
    long[] result = PdfSessions.select(book);
    if (result[0] != expected) throw new AssertionError(book + " selected " + result[0]);
    checks++;
  }
  public static void main(String[] args) throws Exception {
    NativeExporter.live = new long[0];
    PdfSessions.begin("manual");
    NativeExporter.live = new long[] {10, 7000, 100};
    expect("manual", 10);

    PdfSessions.begin("chemistry");
    NativeExporter.live = new long[] {10, 7000, 100, 20, 41000, 200};
    expect("chemistry", 20);
    PdfSessions.begin("manual");
    expect("manual", 10);

    // The same input can have a new wrapper address after reopening a reader.
    NativeExporter.live = new long[] {11, 7000, 100, 20, 41000, 200};
    expect("manual", 11);

    // Record a book on pause even if the user never exported it.
    NativeExporter.live = new long[0];
    PdfSessions.begin("read-only-A");
    NativeExporter.live = new long[] {30, 8000, 300};
    PdfSessions.remember("read-only-A");
    PdfSessions.begin("next-B");
    NativeExporter.live = new long[] {30, 8000, 300, 40, 9000, 400};
    expect("next-B", 40);

    // Some SDK versions create the new input before loadBook is called.
    NativeExporter.live = new long[] {30, 8000, 300, 40, 9000, 400, 50, 10000, 500};
    PdfSessions.begin("already-loaded-C");
    expect("already-loaded-C", 50);

    NativeExporter.live = new long[] {60, 11000, 600, 70, 12000, 700};
    PdfSessions.begin("ambiguous");
    boolean rejected = false;
    try { PdfSessions.select("ambiguous"); } catch (java.io.IOException expected) { rejected = true; }
    if (!rejected) throw new AssertionError("Ambiguous inputs were accepted");
    checks++;
    System.out.println(checks + " PDF session regression checks passed");
  }
}
