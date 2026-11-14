package local.yul.bookshelfexport;
import java.lang.reflect.*;
final class Reflect {
  static Object call(Object o, String n, Object... args) throws Exception {
    for (Method m : o.getClass().getMethods())
      if (m.getName().equals(n) && m.getParameterTypes().length == args.length) {
        m.setAccessible(true);
        return m.invoke(o, args);
      }
    throw new NoSuchMethodException(n);
  }
  static Object field(Object o, String n) {
    for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) try {
        Field f = c.getDeclaredField(n);
        f.setAccessible(true);
        return f.get(o);
      } catch (Exception ignored) {
      }
    return null;
  }
  static long nativeRef(Object o) {
    Object n = o == null ? null : field(o, "nativeRef");
    return n instanceof Long ? (Long) n : 0;
  }
}
