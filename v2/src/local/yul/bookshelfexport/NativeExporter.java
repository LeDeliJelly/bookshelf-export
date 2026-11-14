package local.yul.bookshelfexport;
public final class NativeExporter {
  static {
    System.loadLibrary("bookshelfexport");
  }
  public static synchronized native long[] listPdfs();
  public static synchronized native int savePdf(long handle, long size, String path);
  public static native long progress();
  public static native long[] diagnostics();
  public static native void cancel();
}
